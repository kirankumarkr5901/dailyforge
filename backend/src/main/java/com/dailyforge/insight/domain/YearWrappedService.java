package com.dailyforge.insight.domain;

import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.insight.domain.FunService.FunTotals;
import com.dailyforge.insight.domain.FunService.SetRow;
import com.dailyforge.insight.domain.FunService.WrappedCard;
import com.dailyforge.insight.domain.MilestoneService.RecapPeriod;
import com.dailyforge.play.domain.FitnessAgeService;
import java.sql.Date;
import java.time.LocalDate;
import java.time.Month;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The year as story cards (owner decisions 2026-12-29). Journal moods and wins are in the story,
 * which only the user sees; {@code share} is the picture they can send, and holds fitness
 * numbers only: no journal, no habit names.
 */
@Service
public class YearWrappedService {

    public record ShareStat(String label, String value) {}

    /** {@code month}: the year's first day. */
    public record YearWrapped(LocalDate month, String title, List<WrappedCard> cards, List<ShareStat> share) {}

    private record Gain(String exercise, double from, double to) {
        double kg() {
            return to - from;
        }
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH);
    /** A month's mood counts with this many pages, so one good day can't make a month. */
    private static final int MIN_MOODS = 4;

    private final JdbcTemplate jdbc;
    private final FunService fun;
    private final MilestoneService milestones;
    private final IdentityService identity;
    private final FitnessAgeService fitnessAge;

    public YearWrappedService(JdbcTemplate jdbc, FunService fun, MilestoneService milestones, IdentityService identity,
                              FitnessAgeService fitnessAge) {
        this.jdbc = jdbc;
        this.fun = fun;
        this.milestones = milestones;
        this.identity = identity;
        this.fitnessAge = fitnessAge;
    }

    @Transactional(readOnly = true)
    public YearWrapped wrapped(UUID userId, int year) {
        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate today = identity.today(userId);
        LocalDate last = LocalDate.of(year, 12, 31);
        LocalDate end = last.isAfter(today) ? today : last;
        String title = "Your " + year + (end.isBefore(last) ? " so far" : "");
        List<WrappedCard> cards = new ArrayList<>();
        List<ShareStat> share = new ArrayList<>();
        if (start.isAfter(today)) {
            return new YearWrapped(start, title, cards, share);
        }

        var recap = milestones.recap(userId, RecapPeriod.YEAR, start);
        FunTotals totals = fun.totalsBetween(userId, start, end);
        List<SetRow> sets = fun.sets(userId, start, end, null);

        if (recap.totalPoints() > 0) {
            cards.add(new WrappedCard("points", String.valueOf(year), number(recap.totalPoints()) + " points",
                    count(recap.workoutDays(), "workout day") + " · " + count(recap.runDays(), "run day") + " · "
                            + count(recap.habitsCompleted(), "habit") + " done"));
        }
        if (recap.workoutDays() > 0) {
            share.add(new ShareStat("Workout days", number(recap.workoutDays())));
        }
        if (totals.volumeLine() != null) {
            cards.add(new WrappedCard("volume", "Moved", FunService.kg(totals.volumeKg()), totals.volumeLine()));
            share.add(new ShareStat("Lifted", FunService.kg(totals.volumeKg())));
        }
        if (totals.distanceLine() != null) {
            String km = String.format(Locale.ROOT, "%,.1f km", totals.distanceKm());
            cards.add(new WrappedCard("distance", "Ran", km, totals.distanceLine()));
            share.add(new ShareStat("Ran", km));
        }
        sets.stream().max(Comparator.comparingDouble(SetRow::e1rm)).ifPresent(top -> {
            cards.add(new WrappedCard("lift", "Top lift", top.exercise(),
                    FunService.kg(top.kg()) + " × " + top.reps() + " on " + top.on().format(DAY)));
            share.add(new ShareStat("Top lift", top.exercise() + ", " + FunService.kg(top.kg()) + " × " + top.reps()));
        });
        Gain gain = biggestGain(sets);
        if (gain != null) {
            cards.add(new WrappedCard("gain", "Biggest gain", gain.exercise(), "From about " + FunService.kg(gain.from()) + " to "
                    + FunService.kg(gain.to()) + " for one rep. That's +" + FunService.kg(gain.kg()) + "."));
            share.add(new ShareStat("Biggest gain", gain.exercise() + ", +" + FunService.kg(gain.kg())));
        }
        bestMonth(userId, start, end, cards);
        fun.longestStreak(userId, start, end).ifPresent(s -> {
            cards.add(new WrappedCard("streak", "Longest streak", s.getValue() + " days", s.getKey()));
            share.add(new ShareStat("Longest streak", s.getValue() + " days"));
        });
        if (recap.goalsCompleted() > 0) {
            cards.add(new WrappedCard("goals", "Goals", count(recap.goalsCompleted(), "goal") + " finished",
                    "You said you would, and you did."));
            share.add(new ShareStat("Goals finished", number(recap.goalsCompleted())));
        }
        if (recap.bestDay() != null) {
            cards.add(new WrappedCard("bestday", "Best day",
                    recap.bestDay().format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)),
                    number(recap.bestDayPoints()) + " points in one day"));
        }
        if (identity.requireSettings(userId).isFeatureEnabled("JOURNAL")) {
            journal(userId, start, end, cards);
        }
        var fa = cards.isEmpty() ? null : fitnessAge.asOf(userId, end);
        if (fa != null && fa.fitnessAge() != null) {
            cards.add(new WrappedCard("fitnessage", "Fitness age", String.valueOf(fa.fitnessAge()), "Where you finish " + year + "."));
        }
        return new YearWrapped(start, title, cards, share);
    }

    /** The lift that rose most from its first 4 weeks to its best after them, by estimated one-rep max. */
    private static Gain biggestGain(List<SetRow> sets) {
        Gain best = null;
        for (var e : sets.stream().collect(Collectors.groupingBy(SetRow::exercise)).entrySet()) {
            LocalDate first = e.getValue().stream().map(SetRow::on).min(Comparator.naturalOrder()).orElseThrow();
            double from = 0;
            double to = 0;
            for (SetRow s : e.getValue()) {
                if (ChronoUnit.DAYS.between(first, s.on()) < 28) {
                    from = Math.max(from, s.e1rm());
                } else {
                    to = Math.max(to, s.e1rm());
                }
            }
            Gain g = new Gain(e.getKey(), from, to);
            if (g.kg() >= 1 && (best == null || g.kg() > best.kg())) {
                best = g;
            }
        }
        return best;
    }

    /** The month that earned the most. Needs two months with points: otherwise there's nothing to beat. */
    private void bestMonth(UUID userId, LocalDate start, LocalDate end, List<WrappedCard> cards) {
        Map<Month, Integer> months = new EnumMap<>(Month.class);
        jdbc.query("SELECT occurred_on, SUM(amount) FROM points_entry WHERE user_id = ? AND amount > 0 AND reversed = FALSE "
                        + "AND reverses_id IS NULL AND occurred_on BETWEEN ? AND ? GROUP BY occurred_on",
                rs -> {
                    months.merge(rs.getDate(1).toLocalDate().getMonth(), rs.getInt(2), Integer::sum);
                },
                userId, Date.valueOf(start), Date.valueOf(end));
        if (months.size() < 2) {
            return;
        }
        var top = months.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow();
        cards.add(new WrappedCard("bestmonth", "Best month", name(top.getKey()), number(top.getValue()) + " points"));
    }

    private void journal(UUID userId, LocalDate start, LocalDate end, List<WrappedCard> cards) {
        record Page(LocalDate on, int mood, String win) {}
        List<Page> pages = jdbc.query(
                "SELECT entry_date, mood, win FROM journal_entry WHERE user_id = ? AND entry_date BETWEEN ? AND ? "
                        + "AND first_written_on IS NOT NULL ORDER BY entry_date",
                (rs, i) -> new Page(rs.getDate(1).toLocalDate(), rs.getInt(2), rs.getString(3).strip()), // no mood reads as 0
                userId, Date.valueOf(start), Date.valueOf(end));
        List<Page> rated = pages.stream().filter(p -> p.mood() > 0).toList();
        Map<Month, Double> byMonth = rated.stream().collect(Collectors.groupingBy(p -> p.on().getMonth())).entrySet().stream()
                .filter(e -> e.getValue().size() >= MIN_MOODS)
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().stream().mapToInt(Page::mood).average().orElse(0)));
        if (!byMonth.isEmpty()) {
            double average = rated.stream().mapToInt(Page::mood).average().orElse(0);
            String detail = String.format(Locale.ENGLISH, "%.1f of 5 flames on average, over %s.", average, count(pages.size(), "page"));
            if (byMonth.size() > 1) {
                Month happiest = byMonth.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
                cards.add(new WrappedCard("mood", "Happiest month", name(happiest), detail));
            } else {
                cards.add(new WrappedCard("mood", "Your mood", String.format(Locale.ENGLISH, "%.1f of 5", average),
                        "On average, over " + count(pages.size(), "page") + "."));
            }
        }
        // Wins from the days that felt best, then told in the order they happened.
        List<Page> wins = pages.stream().filter(p -> !p.win().isEmpty())
                .sorted(Comparator.comparingInt(Page::mood).thenComparing(Page::on).reversed()).limit(3)
                .sorted(Comparator.comparing(Page::on)).toList();
        if (!wins.isEmpty()) {
            cards.add(new WrappedCard("wins", "From your wins jar", wins.size() == 1 ? "One to remember" : wins.size() + " to remember",
                    wins.stream().map(w -> w.on().format(DAY) + ": " + shorten(w.win())).collect(Collectors.joining("\n"))));
        }
    }

    private static String shorten(String s) {
        return s.length() <= 90 ? s : s.substring(0, 87).strip() + "...";
    }

    private static String name(Month m) {
        return m.getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }

    private static String number(long n) {
        return String.format(Locale.ENGLISH, "%,d", n);
    }

    private static String count(long n, String thing) {
        return number(n) + " " + thing + (n == 1 ? "" : "s");
    }
}
