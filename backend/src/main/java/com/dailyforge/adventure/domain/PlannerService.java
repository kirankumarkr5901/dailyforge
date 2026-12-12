package com.dailyforge.adventure.domain;

import com.dailyforge.common.error.ApiException;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adventure planner (fun idea 11, owner decision 2026-12-12): a real adventure on a date,
 * with a countdown and a readiness score. The adventure's type sets targets for the last
 * four weeks of training (six for the longest run); readiness is the average share of
 * each target reached, and the furthest-behind one becomes "train this next".
 */
@Service
public class PlannerService {

    public enum Kind { TREK, RACE_5K, RACE_10K, RACE_HALF, CLIMB }

    public enum Measure { LONGEST_RUN_KM, RUN_KM, LEG_WORKOUTS, MOBILITY, CLIMB_M, STEPS }

    record Target(Measure measure, double goal) {}

    public record Check(Measure measure, String label, double current, double goal, String unit, boolean met) {}

    public record Adventure(UUID id, String name, Kind kind, LocalDate onDate, long daysToGo, boolean past,
                            int readiness, List<Check> checks, String trainNext) {}

    static final int WINDOW_DAYS = 28;
    static final int LONG_RUN_WINDOW_DAYS = 42;

    static List<Target> targets(Kind kind) {
        return switch (kind) {
            case RACE_5K -> List.of(new Target(Measure.LONGEST_RUN_KM, 5), new Target(Measure.RUN_KM, 48),
                    new Target(Measure.LEG_WORKOUTS, 4), new Target(Measure.MOBILITY, 4));
            case RACE_10K -> List.of(new Target(Measure.LONGEST_RUN_KM, 8), new Target(Measure.RUN_KM, 80),
                    new Target(Measure.LEG_WORKOUTS, 6), new Target(Measure.MOBILITY, 4));
            case RACE_HALF -> List.of(new Target(Measure.LONGEST_RUN_KM, 16), new Target(Measure.RUN_KM, 120),
                    new Target(Measure.LEG_WORKOUTS, 6), new Target(Measure.MOBILITY, 6));
            case TREK -> List.of(new Target(Measure.LONGEST_RUN_KM, 6), new Target(Measure.CLIMB_M, 1500),
                    new Target(Measure.LEG_WORKOUTS, 8), new Target(Measure.MOBILITY, 6), new Target(Measure.STEPS, 250_000));
            case CLIMB -> List.of(new Target(Measure.LONGEST_RUN_KM, 5), new Target(Measure.CLIMB_M, 2500),
                    new Target(Measure.LEG_WORKOUTS, 8), new Target(Measure.MOBILITY, 8));
        };
    }

    private final JdbcTemplate jdbc;
    private final AdventureMetrics metrics;
    private final AdventureSupport support;

    public PlannerService(JdbcTemplate jdbc, AdventureMetrics metrics, AdventureSupport support) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.support = support;
    }

    /** Upcoming adventures soonest first, then past ones most recent first. */
    @Transactional(readOnly = true)
    public List<Adventure> list(UUID userId) {
        LocalDate today = support.today(userId);
        List<Adventure> all = jdbc.query("SELECT id, name, kind, on_date FROM adventure WHERE user_id = ?",
                (rs, i) -> view(userId, rs.getObject(1, UUID.class), rs.getString(2), Kind.valueOf(rs.getString(3)),
                        rs.getDate(4).toLocalDate(), today), userId);
        List<Adventure> sorted = new ArrayList<>(all.stream().filter(a -> !a.past())
                .sorted(Comparator.comparing(Adventure::onDate)).toList());
        sorted.addAll(all.stream().filter(Adventure::past).sorted(Comparator.comparing(Adventure::onDate).reversed()).toList());
        return sorted;
    }

    @Transactional
    public Adventure add(UUID userId, String name, Kind kind, LocalDate onDate) {
        LocalDate today = support.today(userId);
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty() || clean.length() > 80) {
            throw ApiException.outOfRange("name", "Give it a name, up to 80 characters.");
        }
        if (onDate.isBefore(today) || onDate.isAfter(today.plusYears(2))) {
            throw ApiException.outOfRange("onDate", "Pick a date from today to two years ahead.");
        }
        Integer upcoming = jdbc.queryForObject("SELECT COUNT(*) FROM adventure WHERE user_id = ? AND on_date >= ?",
                Integer.class, userId, Date.valueOf(today));
        if (upcoming != null && upcoming >= 10) {
            throw ApiException.outOfRange("onDate", "You have 10 adventures planned already.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO adventure (id, user_id, name, kind, on_date, created_on, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                id, userId, clean, kind.name(), Date.valueOf(onDate), Date.valueOf(today), Timestamp.from(Instant.now()));
        return view(userId, id, clean, kind, onDate, today);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        if (jdbc.update("DELETE FROM adventure WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("That adventure");
        }
    }

    /** The soonest upcoming adventure, for Home. */
    @Transactional(readOnly = true)
    public Adventure next(UUID userId) {
        return list(userId).stream().filter(a -> !a.past()).findFirst().orElse(null);
    }

    private Adventure view(UUID userId, UUID id, String name, Kind kind, LocalDate onDate, LocalDate today) {
        boolean past = onDate.isBefore(today);
        LocalDate asOf = past ? onDate : today;
        List<Check> checks = targets(kind).stream().map(t -> check(userId, t, asOf)).toList();
        double share = checks.stream().mapToDouble(c -> Math.min(1.0, c.current() / c.goal())).average().orElse(0);
        Check behind = checks.stream().filter(c -> !c.met())
                .min(Comparator.comparingDouble(c -> c.current() / c.goal())).orElse(null);
        return new Adventure(id, name, kind, onDate, Math.max(0, ChronoUnit.DAYS.between(today, onDate)), past,
                (int) Math.round(share * 100), checks, past ? null : trainNext(behind));
    }

    private Check check(UUID userId, Target t, LocalDate asOf) {
        LocalDate from = asOf.minusDays(WINDOW_DAYS - 1);
        double current = switch (t.measure()) {
            case LONGEST_RUN_KM -> metrics.longestRunKm(userId, asOf.minusDays(LONG_RUN_WINDOW_DAYS - 1), asOf);
            case RUN_KM -> metrics.runKm(userId, from, asOf);
            case LEG_WORKOUTS -> metrics.legWorkoutDays(userId, from, asOf);
            case MOBILITY -> metrics.mobilitySessions(userId, from, asOf);
            case CLIMB_M -> metrics.climbMetres(userId, from, asOf);
            case STEPS -> metrics.steps(userId, from, asOf);
        };
        current = Math.round(current * 10) / 10.0;
        return new Check(t.measure(), label(t.measure()), current, t.goal(), unit(t.measure()), current >= t.goal());
    }

    static String label(Measure m) {
        return switch (m) {
            case LONGEST_RUN_KM -> "Longest run, last 6 weeks";
            case RUN_KM -> "Run, last 4 weeks";
            case LEG_WORKOUTS -> "Leg workouts, last 4 weeks";
            case MOBILITY -> "Mobility sessions, last 4 weeks";
            case CLIMB_M -> "Climbed, last 4 weeks";
            case STEPS -> "Steps, last 4 weeks";
        };
    }

    static String unit(Measure m) {
        return switch (m) {
            case LONGEST_RUN_KM, RUN_KM -> "km";
            case CLIMB_M -> "m";
            case STEPS -> "steps";
            default -> "";
        };
    }

    static String trainNext(Check c) {
        if (c == null) {
            return "You're on track. Keep it steady.";
        }
        double gap = Math.max(0, c.goal() - c.current());
        return switch (c.measure()) {
            case LONGEST_RUN_KM -> "Build your long run: aim for " + fmt(c.goal()) + " km in one go.";
            case RUN_KM -> "Run " + fmt(gap) + " km more over the next weeks.";
            case LEG_WORKOUTS -> "Add " + (int) Math.ceil(gap) + " more leg day" + (gap > 1 ? "s" : "") + ".";
            case MOBILITY -> "Fit in " + (int) Math.ceil(gap) + " more mobility session" + (gap > 1 ? "s" : "") + ".";
            case CLIMB_M -> "Climb " + fmt(gap) + " m more: incline walks, stairs or a hike.";
            case STEPS -> "Walk more: " + String.format("%,d", (long) gap) + " steps to go.";
        };
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.format("%.1f", v);
    }
}
