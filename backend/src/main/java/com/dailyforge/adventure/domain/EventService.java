package com.dailyforge.adventure.domain;

import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.RolloverParticipant;
import java.sql.Date;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Seasonal events (fun idea 18, owner decision 2026-12-12): New Year reset, Monsoon running
 * and Diwali step week, plus a mini-event in every other month. Each repeats yearly, has
 * its own badge, and pays once a year when finished inside its dates.
 */
@Service
public class EventService implements RolloverParticipant {

    static final String SOURCE = "EVENT";

    public enum Measure { BEST_HABIT_DAYS, WORKOUT_DAYS, SQUAT_REPS, RUN_KM, MOBILITY, STEPS, HABIT_TICKS }

    public record Event(String key, String name, String badge, String goal, Measure measure, int target) {}

    public static final List<Event> EVENTS = List.of(
            new Event("NEW_YEAR", "New Year reset", "Fresh Start", "Do one habit on 30 days", Measure.BEST_HABIT_DAYS, 30),
            new Event("FEB_14", "Fourteen in February", "February Fourteen", "Train on 14 days", Measure.WORKOUT_DAYS, 14),
            new Event("MAR_SQUAT", "March squat month", "Squat Champion", "Do 500 squat reps", Measure.SQUAT_REPS, 500),
            new Event("APR_50", "April 50", "Fifty in April", "Run 50 km", Measure.RUN_KM, 50),
            new Event("MAY_MOBILITY", "Mobility May", "Supple", "Do 12 mobility sessions", Measure.MOBILITY, 12),
            new Event("MONSOON", "Monsoon running", "Rain Runner", "Run 100 km through the monsoon", Measure.RUN_KM, 100),
            new Event("OCT_STEPS", "Step-tober", "Step-tober", "Walk 250,000 steps", Measure.STEPS, 250_000),
            new Event("DIWALI", "Diwali step week", "Festival of Steps", "Walk 70,000 steps in Diwali week", Measure.STEPS, 70_000),
            new Event("NOV_16", "No-quit November", "No Quit", "Train on 16 days", Measure.WORKOUT_DAYS, 16),
            new Event("DEC_100", "December 100", "Century", "Tick off 100 habits", Measure.HABIT_TICKS, 100));

    /** Lakshmi Puja day. Diwali week runs three days either side. Years not listed have no Diwali event. */
    static final Map<Integer, LocalDate> DIWALI = Map.of(
            2026, LocalDate.of(2026, 11, 8),
            2027, LocalDate.of(2027, 10, 29),
            2028, LocalDate.of(2028, 10, 17),
            2029, LocalDate.of(2029, 11, 5),
            2030, LocalDate.of(2030, 10, 26));

    public record Window(LocalDate start, LocalDate end) {
        boolean contains(LocalDate d) {
            return !d.isBefore(start) && !d.isAfter(end);
        }
    }

    public record Live(String key, String name, String badge, String goal, LocalDate start, LocalDate end,
                       long daysLeft, double progress, int target, boolean finished) {}

    public record Upcoming(String key, String name, String goal, LocalDate start, LocalDate end) {}

    public record Badge(String key, String name, String badge, int year, LocalDate finishedOn) {}

    public record Status(List<Live> live, List<Upcoming> upcoming, List<Badge> badges, int points) {}

    private final JdbcTemplate jdbc;
    private final AdventureMetrics metrics;
    private final AdventureSupport support;

    public EventService(JdbcTemplate jdbc, AdventureMetrics metrics, AdventureSupport support) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.support = support;
    }

    static Optional<Window> window(Event e, int year) {
        return switch (e.key()) {
            case "NEW_YEAR" -> Optional.of(new Window(LocalDate.of(year, 1, 1), LocalDate.of(year, 1, 30)));
            case "MONSOON" -> Optional.of(new Window(LocalDate.of(year, 6, 1), LocalDate.of(year, 9, 30)));
            case "DIWALI" -> Optional.ofNullable(DIWALI.get(year)).map(d -> new Window(d.minusDays(3), d.plusDays(3)));
            default -> Optional.of(month(year, switch (e.key()) {
                case "FEB_14" -> Month.FEBRUARY;
                case "MAR_SQUAT" -> Month.MARCH;
                case "APR_50" -> Month.APRIL;
                case "MAY_MOBILITY" -> Month.MAY;
                case "OCT_STEPS" -> Month.OCTOBER;
                case "NOV_16" -> Month.NOVEMBER;
                default -> Month.DECEMBER;
            }));
        };
    }

    private static Window month(int year, Month m) {
        YearMonth ym = YearMonth.of(year, m);
        return new Window(ym.atDay(1), ym.atEndOfMonth());
    }

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        LocalDate today = support.today(userId);
        List<Live> live = new ArrayList<>();
        List<Upcoming> upcoming = new ArrayList<>();
        for (Event e : EVENTS) {
            for (int year = today.getYear(); year <= today.getYear() + 1; year++) {
                Optional<Window> w = window(e, year);
                if (w.isEmpty()) continue;
                Window win = w.get();
                if (win.contains(today)) {
                    live.add(new Live(e.key(), e.name(), e.badge(), e.goal(), win.start(), win.end(),
                            ChronoUnit.DAYS.between(today, win.end()), progress(userId, e, win, today), e.target(),
                            finished(userId, e.key(), year)));
                } else if (win.start().isAfter(today)) {
                    upcoming.add(new Upcoming(e.key(), e.name(), e.goal(), win.start(), win.end()));
                    break;
                }
            }
        }
        List<Badge> badges = jdbc.query("SELECT event_key, event_year, finished_on FROM event_finish WHERE user_id = ? ORDER BY finished_on DESC",
                (rs, i) -> {
                    Event e = event(rs.getString(1));
                    return new Badge(e.key(), e.name(), e.badge(), rs.getInt(2), rs.getDate(3).toLocalDate());
                },
                userId);
        List<Upcoming> soonest = upcoming.stream().sorted(Comparator.comparing(Upcoming::start)).limit(3).toList();
        return new Status(live, soonest, badges, support.rulePoints("EVENT_DONE", userId));
    }

    /** Finishes every live event whose goal is met by this day, paying each once. */
    @Transactional
    public PointsResult settle(UUID userId, LocalDate day) {
        List<PointsResult> paid = new ArrayList<>();
        for (Event e : EVENTS) {
            Optional<Window> w = window(e, day.getYear());
            if (w.isEmpty() || !w.get().contains(day) || finished(userId, e.key(), day.getYear())) {
                continue;
            }
            if (progress(userId, e, w.get(), day) >= e.target()) {
                jdbc.update("INSERT INTO event_finish (user_id, event_key, event_year, finished_on) VALUES (?, ?, ?, ?)",
                        userId, e.key(), day.getYear(), Date.valueOf(day));
                paid.add(support.payOnce(userId, day, "EVENT_DONE", SOURCE, null,
                        e.name() + " finished: " + e.badge() + " badge", "event:" + e.key() + ":" + day.getYear()));
            }
        }
        return AdventureSupport.combine(userId, paid, support);
    }

    @Override
    @Transactional
    public void onDayClosed(UUID userId, LocalDate closedDate) {
        settle(userId, closedDate);
    }

    double progress(UUID userId, Event e, Window w, LocalDate day) {
        LocalDate to = day.isBefore(w.end()) ? day : w.end();
        return switch (e.measure()) {
            case BEST_HABIT_DAYS -> metrics.bestHabitDays(userId, w.start(), to);
            case WORKOUT_DAYS -> metrics.workoutDays(userId, w.start(), to);
            case SQUAT_REPS -> metrics.repsOf(userId, "squat", w.start(), to);
            case RUN_KM -> Math.floor(metrics.runKm(userId, w.start(), to) * 10) / 10.0;
            case MOBILITY -> metrics.mobilitySessions(userId, w.start(), to);
            case STEPS -> metrics.steps(userId, w.start(), to);
            case HABIT_TICKS -> metrics.habitTicks(userId, w.start(), to);
        };
    }

    private boolean finished(UUID userId, String key, int year) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM event_finish WHERE user_id = ? AND event_key = ? AND event_year = ?",
                Integer.class, userId, key, year);
        return n != null && n > 0;
    }

    static Event event(String key) {
        return EVENTS.stream().filter(e -> e.key().equals(key)).findFirst().orElseThrow();
    }
}
