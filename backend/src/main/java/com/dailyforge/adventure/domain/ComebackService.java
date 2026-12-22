package com.dailyforge.adventure.domain;

import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.RolloverParticipant;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The comeback quest (owner request 2026-12-21). After three days in a row with no movement (a
 * workout, run, mobility session, skill practice or activity; habits alone don't count), a
 * three-day quest starts: day 1 and day 2 any movement, day 3 a full planned workout or a run.
 * The days run in a row; a missed one ends the quest quietly. Finishing pays a bonus.
 */
@Service
public class ComebackService implements RolloverParticipant {

    public enum StepState { DONE, TODAY, UPCOMING, MISSED }

    public record Step(int day, LocalDate on, String ask, StepState state) {}

    public record Quest(UUID id, LocalDate startedOn, String status, List<Step> steps, int points) {}

    static final int QUIET_DAYS = 3;
    /** Only someone who moved in the month before the gap is invited back. */
    static final int RECENT_DAYS = 30;
    static final String SOURCE = "COMEBACK";

    private static final List<String> ASKS = List.of(
            "Move for about 15 minutes: a workout, run, mobility, a skill or a sport",
            "Move again: anything counts",
            "A full planned workout or a run");

    private final JdbcTemplate jdbc;
    private final AdventureMetrics metrics;
    private final AdventureSupport support;

    public ComebackService(JdbcTemplate jdbc, AdventureMetrics metrics, AdventureSupport support) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.support = support;
    }

    private record Row(UUID id, LocalDate startedOn, String status, LocalDate endedOn) {}

    /**
     * Settles a running quest (finished, or lapsed on a missed day), then starts a new one if
     * the last three days were quiet. Returns what was paid.
     */
    @Transactional
    public PointsResult settle(UUID userId, LocalDate today) {
        PointsResult paid = support.none(userId);
        Row active = latest(userId);
        if (active != null && "ACTIVE".equals(active.status())) {
            paid = judge(userId, active, today);
        }
        maybeStart(userId, today);
        return paid;
    }

    /** The quest to show: one running, or one that finished today. Null otherwise. */
    @Transactional(readOnly = true)
    public Quest current(UUID userId, LocalDate today) {
        Row r = latest(userId);
        if (r == null) {
            return null;
        }
        boolean show = "ACTIVE".equals(r.status()) || ("DONE".equals(r.status()) && today.equals(r.endedOn()));
        if (!show) {
            return null;
        }
        Set<LocalDate> moved = metrics.movementDays(userId, r.startedOn(), r.startedOn().plusDays(2));
        Set<LocalDate> full = metrics.fullWorkoutOrRunDays(userId, r.startedOn(), r.startedOn().plusDays(2));
        List<Step> steps = new ArrayList<>();
        for (int d = 0; d < 3; d++) {
            LocalDate on = r.startedOn().plusDays(d);
            boolean met = met(d, on, moved, full);
            StepState state = met ? StepState.DONE
                    : on.equals(today) ? StepState.TODAY
                    : on.isAfter(today) ? StepState.UPCOMING : StepState.MISSED;
            steps.add(new Step(d + 1, on, ASKS.get(d), state));
        }
        return new Quest(r.id(), r.startedOn(), r.status(), steps, support.rulePoints("COMEBACK", userId));
    }

    @Override
    @Transactional
    public void onDayClosed(UUID userId, LocalDate closedDate) {
        settle(userId, closedDate.plusDays(1));
    }

    private PointsResult judge(UUID userId, Row q, LocalDate today) {
        Set<LocalDate> moved = metrics.movementDays(userId, q.startedOn(), q.startedOn().plusDays(2));
        Set<LocalDate> full = metrics.fullWorkoutOrRunDays(userId, q.startedOn(), q.startedOn().plusDays(2));
        for (int d = 0; d < 3; d++) {
            LocalDate on = q.startedOn().plusDays(d);
            boolean met = met(d, on, moved, full);
            if (!met && on.isBefore(today)) {
                jdbc.update("UPDATE comeback_quest SET status = 'LAPSED', ended_on = ? WHERE id = ?", Date.valueOf(on), q.id());
                return support.none(userId);
            }
            if (!met) {
                return support.none(userId); // today's step is still open
            }
        }
        LocalDate finished = q.startedOn().plusDays(2);
        jdbc.update("UPDATE comeback_quest SET status = 'DONE', ended_on = ? WHERE id = ?", Date.valueOf(finished), q.id());
        return support.payOnce(userId, finished, "COMEBACK", SOURCE, q.id(), "Comeback quest", "comeback:" + q.id());
    }

    private static boolean met(int dayIndex, LocalDate on, Set<LocalDate> moved, Set<LocalDate> full) {
        return dayIndex == 2 ? full.contains(on) : moved.contains(on);
    }

    private void maybeStart(UUID userId, LocalDate today) {
        Row last = latest(userId);
        if (last != null && "ACTIVE".equals(last.status())) {
            return;
        }
        LocalDate gapStart = today.minusDays(QUIET_DAYS);
        // A quest that began inside the gap (and lapsed) isn't followed straight away by another.
        if (last != null && !last.startedOn().isBefore(gapStart)) {
            return;
        }
        if (!metrics.movementDays(userId, gapStart, today.minusDays(1)).isEmpty()) {
            return;
        }
        if (metrics.movementDays(userId, gapStart.minusDays(RECENT_DAYS), gapStart.minusDays(1)).isEmpty()) {
            return;
        }
        jdbc.update("INSERT INTO comeback_quest (id, user_id, started_on, status, created_at) VALUES (?, ?, ?, 'ACTIVE', ?)",
                UUID.randomUUID(), userId, Date.valueOf(today), Timestamp.from(Instant.now()));
    }

    private Row latest(UUID userId) {
        return jdbc.query("SELECT id, started_on, status, ended_on FROM comeback_quest WHERE user_id = ? "
                                + "ORDER BY started_on DESC, created_at DESC",
                        (rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getString(3),
                                rs.getDate(4) == null ? null : rs.getDate(4).toLocalDate()),
                        userId)
                .stream().findFirst().orElse(null);
    }
}
