package com.dailyforge.adventure.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.RolloverParticipant;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Weekly bounties (owner request 2026-12-21): every Monday, three targets made from the user's
 * own last four weeks, each about a tenth above their usual. Each pays when reached, all three
 * pay a bonus, and one bounty a week can be rerolled before it's done.
 */
@Service
public class BountyService implements RolloverParticipant {

    public enum Metric { WORKOUTS, VOLUME_KG, RUN_KM, MOBILITY, STEPS, PROTEIN_DAYS, HABIT_TICKS, JOURNAL_DAYS, SKILL_DAYS }

    public record Bounty(UUID id, int slot, Metric metric, String label, String unit, int target, int progress, boolean done) {}

    public record Week(LocalDate weekStart, LocalDate weekEnd, List<Bounty> bounties, boolean rerollUsed,
                       int pointsEach, int pointsAll, boolean allDone) {}

    static final String SOURCE = "BOUNTY";
    private static final double STRETCH = 1.10;
    private static final int BASELINE_WEEKS = 4;

    /** Used when the user hasn't done enough of anything yet; the first eligible ones win. */
    private static final List<Metric> STARTERS = List.of(Metric.WORKOUTS, Metric.MOBILITY, Metric.STEPS, Metric.HABIT_TICKS);

    private final JdbcTemplate jdbc;
    private final AdventureMetrics metrics;
    private final AdventureSupport support;

    public BountyService(JdbcTemplate jdbc, AdventureMetrics metrics, AdventureSupport support) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.support = support;
    }

    static LocalDate mondayOf(LocalDate day) {
        return day.with(DayOfWeek.MONDAY);
    }

    /** This week's bounties, made on first look. */
    @Transactional
    public Week week(UUID userId, LocalDate today) {
        LocalDate monday = mondayOf(today);
        ensure(userId, monday);
        return view(userId, monday, today);
    }

    /** Swaps one bounty that isn't done for another kind. Once a week. */
    @Transactional
    public Week reroll(UUID userId, UUID bountyId) {
        LocalDate today = support.today(userId);
        LocalDate monday = mondayOf(today);
        ensure(userId, monday);
        Boolean used = jdbc.queryForObject("SELECT rerolled FROM bounty_week WHERE user_id = ? AND week_start = ?",
                Boolean.class, userId, Date.valueOf(monday));
        if (Boolean.TRUE.equals(used)) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "You've already rerolled this week.");
        }
        List<Row> rows = rows(userId, monday);
        Row row = rows.stream().filter(r -> r.id().equals(bountyId)).findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, HttpStatus.NOT_FOUND, "That bounty isn't this week's."));
        if (row.doneOn() != null) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That bounty is already done.");
        }
        List<Metric> taken = rows.stream().map(Row::metric).toList();
        Candidate next = candidates(userId, monday).stream().filter(c -> !taken.contains(c.metric())).findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "There's nothing else to swap it for."));
        jdbc.update("UPDATE bounty SET metric = ?, target = ? WHERE id = ?", next.metric().name(), next.target(), bountyId);
        jdbc.update("UPDATE bounty_week SET rerolled = TRUE WHERE user_id = ? AND week_start = ?", userId, Date.valueOf(monday));
        return view(userId, monday, today);
    }

    /** Pays every bounty reached in this week and last week, once each. */
    @Transactional
    public PointsResult settle(UUID userId, LocalDate today) {
        List<PointsResult> paid = new ArrayList<>();
        for (LocalDate monday : List.of(mondayOf(today).minusWeeks(1), mondayOf(today))) {
            paid.add(settleWeek(userId, monday, today));
        }
        return AdventureSupport.combine(userId, paid, support);
    }

    @Override
    @Transactional
    public void onDayClosed(UUID userId, LocalDate closedDate) {
        Integer any = jdbc.queryForObject("SELECT COUNT(*) FROM bounty_week WHERE user_id = ? AND week_start = ?",
                Integer.class, userId, Date.valueOf(mondayOf(closedDate)));
        if (any != null && any > 0) {
            settleWeek(userId, mondayOf(closedDate), closedDate);
        }
    }

    private PointsResult settleWeek(UUID userId, LocalDate monday, LocalDate today) {
        List<Row> rows = rows(userId, monday);
        if (rows.isEmpty()) {
            return support.none(userId);
        }
        LocalDate end = min(monday.plusDays(6), today);
        List<PointsResult> paid = new ArrayList<>();
        boolean all = true;
        for (Row r : rows) {
            boolean reached = r.doneOn() != null || progress(userId, r.metric(), monday, end) >= r.target();
            if (reached && r.doneOn() == null) {
                jdbc.update("UPDATE bounty SET done_on = ? WHERE id = ?", Date.valueOf(end), r.id());
                paid.add(support.payOnce(userId, end, "BOUNTY", SOURCE, r.id(),
                        "Bounty: " + label(r.metric()), "bounty:" + r.id()));
            }
            all &= reached;
        }
        if (all) {
            paid.add(support.payOnce(userId, end, "BOUNTY_ALL", SOURCE, null,
                    "All three bounties", "bounty-all:" + userId + ":" + monday));
        }
        return AdventureSupport.combine(userId, paid, support);
    }

    // ------------------------------------------------------------------ making the week

    private record Row(UUID id, int slot, Metric metric, int target, LocalDate doneOn) {}

    record Candidate(Metric metric, int target) {}

    private void ensure(UUID userId, LocalDate monday) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM bounty_week WHERE user_id = ? AND week_start = ?",
                Integer.class, userId, Date.valueOf(monday));
        if (n != null && n > 0) {
            return;
        }
        jdbc.update("INSERT INTO bounty_week (user_id, week_start, rerolled, created_at) VALUES (?, ?, FALSE, ?)",
                userId, Date.valueOf(monday), Timestamp.from(Instant.now()));
        List<Candidate> picks = candidates(userId, monday);
        for (int slot = 1; slot <= 3 && slot <= picks.size(); slot++) {
            Candidate c = picks.get(slot - 1);
            jdbc.update("INSERT INTO bounty (id, user_id, week_start, slot, metric, target) VALUES (?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), userId, Date.valueOf(monday), slot, c.metric().name(), c.target());
        }
    }

    /**
     * Every kind the user has done in the four weeks before, in a fixed shuffled order for the
     * week (so a reroll always offers the next one), then starters for anything missing.
     */
    List<Candidate> candidates(UUID userId, LocalDate monday) {
        LocalDate from = monday.minusWeeks(BASELINE_WEEKS);
        LocalDate to = monday.minusDays(1);
        List<Candidate> done = new ArrayList<>();
        for (Metric m : Metric.values()) {
            double weekly = progress(userId, m, from, to) / (double) BASELINE_WEEKS;
            if (weekly > 0) {
                done.add(new Candidate(m, target(m, weekly)));
            }
        }
        Collections.shuffle(done, new Random(userId.hashCode() * 31L + monday.toEpochDay()));
        List<Candidate> all = new ArrayList<>(done);
        for (Metric m : STARTERS) {
            if (all.stream().noneMatch(c -> c.metric() == m)) {
                all.add(new Candidate(m, starter(m)));
            }
        }
        return all;
    }

    /** About a tenth above the usual, rounded up to a sensible step; day counts never pass 7. */
    static int target(Metric m, double weekly) {
        double t = weekly * STRETCH;
        return switch (m) {
            case VOLUME_KG -> (int) Math.max(100, Math.ceil(t / 100) * 100);
            case STEPS -> (int) Math.max(1000, Math.ceil(t / 1000) * 1000);
            case RUN_KM, HABIT_TICKS, MOBILITY -> (int) Math.max(1, Math.ceil(t));
            case WORKOUTS, PROTEIN_DAYS, JOURNAL_DAYS, SKILL_DAYS -> (int) Math.min(7, Math.max(1, Math.ceil(t)));
        };
    }

    static int starter(Metric m) {
        return switch (m) {
            case WORKOUTS -> 2;
            case MOBILITY -> 1;
            case STEPS -> 35000;
            case HABIT_TICKS -> 7;
            default -> 1;
        };
    }

    int progress(UUID userId, Metric m, LocalDate from, LocalDate to) {
        return switch (m) {
            case WORKOUTS -> metrics.workoutDays(userId, from, to);
            case VOLUME_KG -> metrics.volumeKg(userId, from, to);
            case RUN_KM -> (int) Math.floor(metrics.runKm(userId, from, to));
            case MOBILITY -> metrics.mobilitySessions(userId, from, to);
            case STEPS -> metrics.steps(userId, from, to);
            case PROTEIN_DAYS -> metrics.proteinTargetDays(userId, from, to);
            case HABIT_TICKS -> metrics.habitTicks(userId, from, to);
            case JOURNAL_DAYS -> metrics.journalDays(userId, from, to);
            case SKILL_DAYS -> metrics.skillDays(userId, from, to);
        };
    }

    // ------------------------------------------------------------------ reading

    private Week view(UUID userId, LocalDate monday, LocalDate today) {
        LocalDate end = min(monday.plusDays(6), today);
        List<Bounty> out = new ArrayList<>();
        for (Row r : rows(userId, monday)) {
            int p = progress(userId, r.metric(), monday, end);
            out.add(new Bounty(r.id(), r.slot(), r.metric(), label(r.metric()), unit(r.metric()), r.target(),
                    Math.min(p, r.target()), r.doneOn() != null || p >= r.target()));
        }
        Boolean used = jdbc.queryForObject("SELECT rerolled FROM bounty_week WHERE user_id = ? AND week_start = ?",
                Boolean.class, userId, Date.valueOf(monday));
        boolean allDone = !out.isEmpty() && out.stream().allMatch(Bounty::done);
        return new Week(monday, monday.plusDays(6), out, Boolean.TRUE.equals(used),
                support.rulePoints("BOUNTY", userId), support.rulePoints("BOUNTY_ALL", userId), allDone);
    }

    private List<Row> rows(UUID userId, LocalDate monday) {
        return jdbc.query("SELECT id, slot, metric, target, done_on FROM bounty WHERE user_id = ? AND week_start = ? ORDER BY slot",
                (rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getInt(2), Metric.valueOf(rs.getString(3)), rs.getInt(4),
                        rs.getDate(5) == null ? null : rs.getDate(5).toLocalDate()),
                userId, Date.valueOf(monday));
    }

    static String label(Metric m) {
        return switch (m) {
            case WORKOUTS -> "Workout days";
            case VOLUME_KG -> "Volume lifted";
            case RUN_KM -> "Run distance";
            case MOBILITY -> "Mobility sessions";
            case STEPS -> "Steps";
            case PROTEIN_DAYS -> "Protein target days";
            case HABIT_TICKS -> "Habit ticks";
            case JOURNAL_DAYS -> "Journal days";
            case SKILL_DAYS -> "Skill practice days";
        };
    }

    static String unit(Metric m) {
        return switch (m) {
            case VOLUME_KG -> "kg";
            case RUN_KM -> "km";
            case STEPS -> "steps";
            default -> "";
        };
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
