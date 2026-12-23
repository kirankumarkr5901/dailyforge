package com.dailyforge.adventure.domain;

import com.dailyforge.adventure.domain.GauntletCatalog.Challenge;
import com.dailyforge.adventure.domain.GauntletCatalog.Kind;
import com.dailyforge.adventure.domain.GauntletCatalog.Score;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.habit.domain.Habit;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.habit.domain.HabitType;
import com.dailyforge.habit.domain.ScheduleDays;
import com.dailyforge.habit.repo.HabitRepository;
import com.dailyforge.points.domain.PointsResult;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Gauntlet (owner design 2026-12-23): one or two surprise days a week, a sealed card with
 * something hard or uncomfortable. It closes at midnight. Finishing pays, beating your own
 * best pays more, and dodging only counts as dodged. About once a month the card is a habit
 * to try for 7 days, then keep or drop.
 */
@Service
public class GauntletService {

    static final String SOURCE = "GAUNTLET";
    static final int REMATCH_DAYS = 28;
    static final int TRIAL_DAYS = 7;
    /** One slip in the 7 days still counts as seeing it through. */
    static final int TRIAL_NEEDED = 6;
    private static final int TRIAL_HABIT_POINTS = 10;
    private static final int MAX_SCORE = 5_000;
    private static final int MAX_OWN = 50;

    private static final String COLUMNS = "on_date, closes_on, challenge_key, title, how, status, opened, swapped, score, beat_best, habit_id, trial_from";

    /** Today's card. While it is sealed, {@code challenge} is null. {@code doable}: false until the day it is for. */
    public record Card(LocalDate onDate, LocalDate closesOn, boolean doable, boolean opened, String status, boolean canSwap,
                       Challenge challenge, Integer best, Integer score, boolean beatBest) {}

    /** The habit being tried. {@code over}: time to keep or drop it. */
    public record Trial(String name, LocalDate from, int day, int days, int ticks, int needed, boolean over) {}

    public record Best(String title, int score, Score unit, int times) {}

    public record Own(UUID id, String text) {}

    public record Status(Card card, Trial trial, int faced, int dodged, List<Best> bests, List<Own> own, int points, int bestPoints) {}

    /** What Home shows: one line, only while there's something to do. */
    public record HomeLine(boolean open, String title, String trialOver) {}

    private record Row(LocalDate onDate, LocalDate closesOn, String key, String title, String how, String status, boolean opened,
                       boolean swapped, Integer score, boolean beatBest, UUID habitId, LocalDate trialFrom) {
        Challenge challenge() {
            return GauntletCatalog.of(key, title, how);
        }

        boolean dealt() {
            return "DEALT".equals(status);
        }
    }

    private final JdbcTemplate jdbc;
    private final AdventureSupport support;
    private final AdventureMetrics metrics;
    private final HabitService habits;
    private final HabitRepository habitRepository;
    private final GauntletHabitPicker picker;

    public GauntletService(JdbcTemplate jdbc, AdventureSupport support, AdventureMetrics metrics, HabitService habits,
                           HabitRepository habitRepository, GauntletHabitPicker picker) {
        this.jdbc = jdbc;
        this.support = support;
        this.metrics = metrics;
        this.habits = habits;
        this.habitRepository = habitRepository;
        this.picker = picker;
    }

    // ------------------------------------------------------------------ the surprise

    /** Whether the Gauntlet opens that day. Worked out, not stored, so nothing gives it away and no lookup is needed. */
    public static boolean opensOn(UUID userId, LocalDate day) {
        return days(userId, day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))).contains(day);
    }

    /** One or two days of the week starting on this Monday, never next to each other, across weeks too. */
    static Set<LocalDate> days(UUID userId, LocalDate monday) {
        Set<LocalDate> days = drawn(userId, monday);
        if (drawn(userId, monday.minusWeeks(1)).contains(monday.minusDays(1))) {
            days.remove(monday);
            if (days.isEmpty()) {
                days.add(monday.plusDays(2));
            }
        }
        return days;
    }

    private static Set<LocalDate> drawn(UUID userId, LocalDate monday) {
        SplittableRandom random = random(userId, monday, 1);
        boolean two = random.nextBoolean();
        int first = random.nextInt(7);
        Set<LocalDate> days = new TreeSet<>(Set.of(monday.plusDays(first)));
        while (two && days.size() < 2) {
            int second = random.nextInt(7);
            if (Math.abs(second - first) >= 2) {
                days.add(monday.plusDays(second));
            }
        }
        return days;
    }

    private static SplittableRandom random(UUID userId, LocalDate day, int salt) {
        return new SplittableRandom(userId.getMostSignificantBits() ^ userId.getLeastSignificantBits() * 31 ^ day.toEpochDay() * 1_000_003L ^ salt);
    }

    /** Puts today's card on the table, if today is a Gauntlet day and it isn't there yet. */
    private void deal(UUID userId, LocalDate today) {
        if (!opensOn(userId, today) || row(userId, today) != null) {
            return;
        }
        Challenge c = habitTurn(userId, today)
                ? GauntletCatalog.of(GauntletCatalog.HABIT_KEY, null, null)
                : draw(userId, today, null, 2);
        jdbc.update("INSERT INTO gauntlet_day (user_id, on_date, closes_on, challenge_key, title) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
                userId, Date.valueOf(today), Date.valueOf(closes(c, today)), c.key(), c.kind() == Kind.OWN ? c.title() : null);
    }

    private static LocalDate closes(Challenge c, LocalDate today) {
        return c.nextDay() ? today.plusDays(1) : today;
    }

    /** A habit card about monthly: never while one is being tried, and not among the first two cards. */
    private boolean habitTurn(UUID userId, LocalDate today) {
        List<Row> all = rows(userId);
        if (all.size() < 2 || all.stream().anyMatch(r -> "TRIAL".equals(r.status()))) {
            return false;
        }
        return all.stream().filter(r -> r.challenge().kind() == Kind.HABIT)
                .noneMatch(r -> r.onDate().isAfter(today.minusDays(REMATCH_DAYS)));
    }

    /** A random kind first, then one of that kind, so no kind crowds out the rest. Nothing from the last 4 weeks. */
    private Challenge draw(UUID userId, LocalDate today, String not, int salt) {
        Set<String> recent = rows(userId).stream().filter(r -> r.onDate().isAfter(today.minusDays(REMATCH_DAYS)))
                .map(Row::key).collect(Collectors.toSet());
        List<Challenge> pool = new ArrayList<>(GauntletCatalog.BUILT_IN);
        own(userId).forEach(o -> pool.add(GauntletCatalog.of(GauntletCatalog.OWN_PREFIX + o.id(), o.text(), null)));
        Map<Kind, List<Challenge>> byKind = pool.stream()
                .filter(c -> !recent.contains(c.key()) && !c.key().equals(not))
                .collect(Collectors.groupingBy(Challenge::kind, () -> new EnumMap<>(Kind.class), Collectors.toList()));
        SplittableRandom random = random(userId, today, salt);
        List<List<Challenge>> kinds = List.copyOf(byKind.values());
        List<Challenge> kind = kinds.get(random.nextInt(kinds.size()));
        return kind.get(random.nextInt(kind.size()));
    }

    // ------------------------------------------------------------------ reading

    @Transactional
    public Status status(UUID userId) {
        LocalDate today = support.today(userId);
        deal(userId, today);
        dropLostTrials(userId);
        List<Row> all = rows(userId);
        int faced = (int) all.stream().filter(r -> !r.dealt() && !"DODGED".equals(r.status())).count();
        int dodged = (int) all.stream().filter(r -> "DODGED".equals(r.status()) || (r.dealt() && r.closesOn().isBefore(today))).count();
        Row live = live(all, today);
        return new Status(live == null ? null : card(all, live, today), trial(userId, all, today), faced, dodged, bests(all), own(userId),
                support.rulePoints("GAUNTLET_DONE", userId), support.rulePoints("GAUNTLET_BEST", userId));
    }

    @Transactional
    public HomeLine home(UUID userId) {
        LocalDate today = support.today(userId);
        deal(userId, today);
        dropLostTrials(userId);
        List<Row> all = rows(userId);
        Row live = live(all, today);
        Trial trial = trial(userId, all, today);
        boolean open = live != null && live.dealt();
        String over = trial != null && trial.over() ? trial.name() : null;
        return open || over != null ? new HomeLine(open, open && live.opened() ? live.challenge().title() : null, over) : null;
    }

    private static Row live(List<Row> all, LocalDate today) {
        return all.stream().filter(r -> !r.closesOn().isBefore(today) && !r.onDate().isAfter(today)).findFirst().orElse(null);
    }

    private Card card(List<Row> all, Row r, LocalDate today) {
        Challenge c = r.opened() ? r.challenge() : null;
        Integer best = c == null || c.score() == Score.NONE ? null : bestBefore(all, r);
        return new Card(r.onDate(), r.closesOn(), !today.isBefore(r.closesOn()), r.opened(), r.status(), r.opened() && !r.swapped() && r.dealt(),
                c, best, r.score(), r.beatBest());
    }

    private static Integer bestBefore(List<Row> all, Row r) {
        return all.stream().filter(x -> x.key().equals(r.key()) && x.score() != null && x.onDate().isBefore(r.onDate()))
                .map(Row::score).max(Integer::compare).orElse(null);
    }

    private static List<Best> bests(List<Row> all) {
        return all.stream().filter(r -> r.score() != null).collect(Collectors.groupingBy(Row::key)).values().stream()
                .map(rs -> new Best(rs.get(0).challenge().title(), rs.stream().mapToInt(Row::score).max().orElse(0),
                        rs.get(0).challenge().score(), rs.size()))
                .sorted(java.util.Comparator.comparing(Best::title)).toList();
    }

    // ------------------------------------------------------------------ facing it

    /**
     * Breaks the seal. A habit card gets its habit here, which may ask the AI, so this is
     * deliberately not one transaction: a slow answer must not hold a database connection.
     */
    public Status open(UUID userId) {
        LocalDate today = support.today(userId);
        Row r = requireLive(userId, today);
        if (!r.opened() && r.challenge().kind() == Kind.HABIT && r.title() == null) {
            List<String> taken = new ArrayList<>(habits.listVisible(userId).stream().map(Habit::getName).toList());
            rows(userId).stream().filter(x -> x.challenge().kind() == Kind.HABIT && x.title() != null).forEach(x -> taken.add(x.title()));
            var idea = picker.pick(userId, taken, facts(userId, today), random(userId, today, 3));
            jdbc.update("UPDATE gauntlet_day SET title = ?, how = ? WHERE user_id = ? AND on_date = ? AND title IS NULL",
                    idea.name(), idea.why(), userId, Date.valueOf(r.onDate()));
        }
        jdbc.update("UPDATE gauntlet_day SET opened = TRUE WHERE user_id = ? AND on_date = ?", userId, Date.valueOf(r.onDate()));
        return status(userId);
    }

    private List<String> facts(UUID userId, LocalDate today) {
        LocalDate from = today.minusDays(27);
        return List.of(
                "Workout days: " + metrics.workoutDays(userId, from, today),
                "Stretching or mobility sessions: " + metrics.mobilitySessions(userId, from, today),
                "Average steps a day: " + metrics.steps(userId, from, today) / 28,
                "Days they wrote a journal page: " + metrics.journalDays(userId, from, today),
                "Days they practised a skill: " + metrics.skillDays(userId, from, today));
    }

    /** Another random one, once per card: for an injury, no bar, or nowhere to do it. Never a habit. */
    @Transactional
    public Status swap(UUID userId) {
        LocalDate today = support.today(userId);
        Row r = requireLive(userId, today);
        if (!r.opened() || r.swapped()) {
            throw conflict(r.swapped() ? "You've used this card's swap." : "Break the seal first.");
        }
        Challenge c = draw(userId, today, r.key(), 4);
        jdbc.update("UPDATE gauntlet_day SET challenge_key = ?, title = ?, how = NULL, closes_on = ?, swapped = TRUE "
                        + "WHERE user_id = ? AND on_date = ? AND swapped = FALSE AND status = 'DEALT'",
                c.key(), c.kind() == Kind.OWN ? c.title() : null, Date.valueOf(closes(c, today)), userId, Date.valueOf(r.onDate()));
        return status(userId);
    }

    /** @param score rounds, reps or seconds; null for a challenge that is only done or not done */
    @Transactional
    public PointsResult finish(UUID userId, Integer score) {
        LocalDate today = support.today(userId);
        Row r = requireLive(userId, today);
        Challenge c = r.challenge();
        if (!r.opened() || c.kind() == Kind.HABIT) {
            throw conflict(r.opened() ? "Accept the habit to try it." : "Break the seal first.");
        }
        if (today.isBefore(r.closesOn())) {
            throw conflict("This one is for tomorrow. Mark it done then.");
        }
        boolean scored = c.score() != Score.NONE;
        if (scored && (score == null || score < 1 || score > MAX_SCORE)) {
            throw ApiException.outOfRange("score", "Enter a score between 1 and 5,000.");
        }
        Integer best = scored ? bestBefore(rows(userId), r) : null;
        boolean beat = best != null && score > best;
        if (jdbc.update("UPDATE gauntlet_day SET status = 'DONE', score = ?, beat_best = ? WHERE user_id = ? AND on_date = ? AND status = 'DEALT'",
                scored ? score : null, beat, userId, Date.valueOf(r.onDate())) == 0) {
            throw conflict("That one is already done.");
        }
        List<PointsResult> paid = new ArrayList<>();
        paid.add(pay(userId, today, r, c.title()));
        if (beat) {
            paid.add(support.payOnce(userId, today, "GAUNTLET_BEST", SOURCE, null, "New best: " + c.title(), "gauntlet-best:" + r.onDate()));
        }
        return AdventureSupport.combine(userId, paid, support);
    }

    @Transactional
    public Status dodge(UUID userId) {
        LocalDate today = support.today(userId);
        Row r = requireLive(userId, today);
        jdbc.update("UPDATE gauntlet_day SET status = 'DODGED' WHERE user_id = ? AND on_date = ? AND status = 'DEALT'",
                userId, Date.valueOf(r.onDate()));
        return status(userId);
    }

    // ------------------------------------------------------------------ the habit trial

    /** Puts the card's habit on the Habits page, starting today. */
    @Transactional
    public Status accept(UUID userId) {
        LocalDate today = support.today(userId);
        Row r = requireLive(userId, today);
        if (!r.opened() || r.challenge().kind() != Kind.HABIT) {
            throw conflict("There's no habit to accept.");
        }
        if (jdbc.update("UPDATE gauntlet_day SET status = 'TRIAL', trial_from = ? WHERE user_id = ? AND on_date = ? AND status = 'DEALT'",
                Date.valueOf(today), userId, Date.valueOf(r.onDate())) == 0) {
            throw conflict("You've already answered this one.");
        }
        Habit habit = habits.create(userId, r.title(), GauntletHabitPicker.DEFAULT_ICON, TRIAL_HABIT_POINTS, HabitType.NORMAL, 0, null, null,
                ScheduleDays.EVERY_DAY, today);
        habitRepository.flush(); // the plain SQL below needs the row to be there
        jdbc.update("UPDATE gauntlet_day SET habit_id = ? WHERE user_id = ? AND on_date = ?", habit.getId(), userId, Date.valueOf(r.onDate()));
        return status(userId);
    }

    /**
     * Ends the trial. Keeping leaves the habit and its streak as they are; dropping takes it
     * off the Habits page. Either way a trial seen through pays. Dropping early is allowed.
     */
    @Transactional
    public PointsResult decide(UUID userId, boolean keep) {
        LocalDate today = support.today(userId);
        List<Row> all = rows(userId);
        Trial trial = trial(userId, all, today);
        if (trial == null) {
            throw conflict("There's no habit on trial.");
        }
        if (keep && !trial.over()) {
            throw conflict("Give it the full 7 days first.");
        }
        Row r = onTrial(all);
        jdbc.update("UPDATE gauntlet_day SET status = ? WHERE user_id = ? AND on_date = ? AND status = 'TRIAL'",
                keep ? "KEPT" : "DROPPED", userId, Date.valueOf(r.onDate()));
        PointsResult paid = trial.over() && trial.ticks() >= TRIAL_NEEDED
                ? pay(userId, today, r, "7 days of " + trial.name())
                : support.none(userId);
        if (!keep) {
            habits.deleteOrArchive(r.habitId(), userId);
        }
        return paid;
    }

    private static Row onTrial(List<Row> all) {
        return all.stream().filter(r -> "TRIAL".equals(r.status())).findFirst().orElse(null);
    }

    private Trial trial(UUID userId, List<Row> all, LocalDate today) {
        Row r = onTrial(all);
        if (r == null || r.habitId() == null) {
            return null;
        }
        LocalDate last = r.trialFrom().plusDays(TRIAL_DAYS - 1);
        Integer ticks = jdbc.queryForObject(
                "SELECT COUNT(*) FROM habit_log WHERE habit_id = ? AND state = 'DONE' AND occurred_on BETWEEN ? AND ?",
                Integer.class, r.habitId(), Date.valueOf(r.trialFrom()), Date.valueOf(last));
        int done = ticks == null ? 0 : ticks;
        int day = (int) Math.min(TRIAL_DAYS, ChronoUnit.DAYS.between(r.trialFrom(), today) + 1);
        return new Trial(r.title(), r.trialFrom(), day, TRIAL_DAYS, done, TRIAL_NEEDED, today.isAfter(last) || done >= TRIAL_DAYS);
    }

    /** The habit was removed on the Habits page: that answers the question. */
    private void dropLostTrials(UUID userId) {
        jdbc.update("UPDATE gauntlet_day SET status = 'DROPPED' WHERE user_id = ? AND status = 'TRIAL' AND (habit_id IS NULL "
                + "OR EXISTS (SELECT 1 FROM habit h WHERE h.id = gauntlet_day.habit_id AND h.archived_at IS NOT NULL))", userId);
    }

    // ------------------------------------------------------------------ the user's own

    @Transactional(readOnly = true)
    public List<Own> own(UUID userId) {
        return jdbc.query("SELECT id, text FROM user_gauntlet WHERE user_id = ? ORDER BY created_at",
                (rs, i) -> new Own(rs.getObject(1, UUID.class), rs.getString(2)), userId);
    }

    @Transactional
    public Own addOwn(UUID userId, String text) {
        String t = text == null ? "" : text.strip();
        if (t.length() < 3 || t.length() > 160) {
            throw ApiException.outOfRange("text", "Use 3 to 160 characters.");
        }
        if (own(userId).size() >= MAX_OWN) {
            throw conflict("That's 50 of your own. Remove one first.");
        }
        Own own = new Own(UUID.randomUUID(), t);
        jdbc.update("INSERT INTO user_gauntlet (id, user_id, text, created_at) VALUES (?, ?, ?, ?)",
                own.id(), userId, t, Timestamp.from(Instant.now()));
        return own;
    }

    @Transactional
    public void deleteOwn(UUID userId, UUID id) {
        if (jdbc.update("DELETE FROM user_gauntlet WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("That challenge");
        }
    }

    // ------------------------------------------------------------------ push

    /** Deals today's card and claims its push, so it goes out once. False if there's nothing to announce. */
    @Transactional
    public boolean claimPush(UUID userId, LocalDate today) {
        deal(userId, today);
        return jdbc.update("UPDATE gauntlet_day SET pushed = TRUE WHERE user_id = ? AND on_date = ? AND pushed = FALSE AND opened = FALSE",
                userId, Date.valueOf(today)) == 1;
    }

    // ------------------------------------------------------------------ shared

    private PointsResult pay(UUID userId, LocalDate today, Row r, String what) {
        return support.payOnce(userId, today, "GAUNTLET_DONE", SOURCE, null, "The Gauntlet: " + what, "gauntlet:" + r.onDate());
    }

    private Row requireLive(UUID userId, LocalDate today) {
        deal(userId, today);
        Row r = live(rows(userId), today);
        if (r == null) {
            throw conflict("The Gauntlet is closed today.");
        }
        if (!r.dealt()) {
            throw conflict("You've already answered this one.");
        }
        return r;
    }

    private Row row(UUID userId, LocalDate day) {
        return rows(userId).stream().filter(r -> r.onDate().equals(day)).findFirst().orElse(null);
    }

    /** Every card so far, newest first: two a week at most, so always few. */
    private List<Row> rows(UUID userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM gauntlet_day WHERE user_id = ? ORDER BY on_date DESC",
                (rs, i) -> {
                    int score = rs.getInt(9);
                    boolean noScore = rs.wasNull();
                    Date from = rs.getDate(12);
                    return new Row(rs.getDate(1).toLocalDate(), rs.getDate(2).toLocalDate(), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getString(6), rs.getBoolean(7), rs.getBoolean(8), noScore ? null : score,
                            rs.getBoolean(10), rs.getObject(11, UUID.class), from == null ? null : from.toLocalDate());
                }, userId);
    }

    private static ApiException conflict(String message) {
        return new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, message);
    }
}
