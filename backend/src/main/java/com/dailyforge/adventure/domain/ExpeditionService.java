package com.dailyforge.adventure.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.RolloverParticipant;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Expeditions (fun idea 14): climb a mountain's height over weeks. Incline treadmill
 * minutes count at {@value AdventureMetrics#CLIMB_METRES_PER_MINUTE} m a minute, and
 * stairs or hikes are logged by hand. Each base camp pays, and so does the summit.
 */
@Service
public class ExpeditionService implements RolloverParticipant {

    static final String SOURCE = "EXPEDITION";

    public record Camp(String name, int metres) {}

    public record Mountain(String key, String name, String blurb, int metres, List<Camp> camps) {}

    public static final List<Mountain> MOUNTAINS = List.of(
            new Mountain("NANDI", "Nandi Hills", "A sunrise favourite near Bengaluru. A good first climb.", 1478,
                    List.of(new Camp("Halfway", 739))),
            new Mountain("MULLAYANAGIRI", "Mullayanagiri", "Karnataka's highest peak.", 1930,
                    List.of(new Camp("Halfway", 965))),
            new Mountain("MONT_BLANC", "Mont Blanc", "The roof of Western Europe.", 4808,
                    List.of(new Camp("Tête Rousse hut", 3167), new Camp("Goûter hut", 3835))),
            new Mountain("KILIMANJARO", "Kilimanjaro", "Africa's highest, through five climate zones.", 5895,
                    List.of(new Camp("Machame camp", 3010), new Camp("Barranco camp", 3976), new Camp("Barafu camp", 4673))),
            new Mountain("EVEREST", "Everest", "The big one. 8,848 m, one incline walk at a time.", 8848,
                    List.of(new Camp("Base camp", 5364), new Camp("Camp 1", 6065), new Camp("Camp 2", 6400),
                            new Camp("Camp 3", 7162), new Camp("Camp 4", 7950))));

    public record Active(UUID id, Mountain mountain, LocalDate startedOn, int climbed, int percent, Camp nextCamp,
                         int campsReached, long days) {}

    public record Finished(UUID id, String key, String name, int metres, LocalDate startedOn, LocalDate finishedOn) {}

    public record Climb(UUID id, LocalDate on, int metres, String note) {}

    public record Status(Active active, List<Finished> finished, List<Mountain> mountains, List<Climb> recentClimbs,
                         int metresPerMinute) {}

    private final JdbcTemplate jdbc;
    private final AdventureMetrics metrics;
    private final AdventureSupport support;

    public ExpeditionService(JdbcTemplate jdbc, AdventureMetrics metrics, AdventureSupport support) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.support = support;
    }

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        LocalDate today = support.today(userId);
        List<Finished> finished = jdbc.query(
                "SELECT id, expedition_key, started_on, finished_on FROM expedition_run WHERE user_id = ? AND status = 'DONE' "
                        + "ORDER BY finished_on DESC",
                (rs, i) -> {
                    Mountain m = mountain(rs.getString(2));
                    return new Finished(rs.getObject(1, UUID.class), m.key(), m.name(), m.metres(),
                            rs.getDate(3).toLocalDate(), rs.getDate(4).toLocalDate());
                },
                userId);
        List<Climb> climbs = jdbc.query(
                "SELECT id, occurred_on, metres, note FROM climb_log WHERE user_id = ? ORDER BY occurred_on DESC, created_at DESC LIMIT 5",
                (rs, i) -> new Climb(rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getInt(3), rs.getString(4)),
                userId);
        return new Status(active(userId, today), finished, MOUNTAINS, climbs, AdventureMetrics.CLIMB_METRES_PER_MINUTE);
    }

    @Transactional
    public PointsResult start(UUID userId, String key) {
        Mountain m = mountain(key);
        if (activeRow(userId) != null) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Finish or leave your current expedition first.");
        }
        jdbc.update("INSERT INTO expedition_run (id, user_id, expedition_key, started_on, status, created_at) VALUES (?, ?, ?, ?, 'ACTIVE', ?)",
                UUID.randomUUID(), userId, m.key(), Date.valueOf(support.today(userId)), Timestamp.from(Instant.now()));
        return support.none(userId);
    }

    /** Leaves the expedition. Camps already reached keep their points. */
    @Transactional
    public void abandon(UUID userId) {
        if (jdbc.update("UPDATE expedition_run SET status = 'ABANDONED', finished_on = ? WHERE user_id = ? AND status = 'ACTIVE'",
                Date.valueOf(support.today(userId)), userId) == 0) {
            throw ApiException.notFound("An expedition under way");
        }
    }

    @Transactional
    public PointsResult logClimb(UUID userId, LocalDate on, int metres, String note) {
        LocalDate today = support.today(userId);
        if (on == null || on.isAfter(today) || on.isBefore(today.minusDays(30))) {
            throw ApiException.outOfRange("on", "Pick a day in the last 30 days.");
        }
        if (metres < 1 || metres > 5000) {
            throw ApiException.outOfRange("metres", "Between 1 and 5,000 m.");
        }
        String clean = note == null || note.isBlank() ? null : note.trim();
        if (clean != null && clean.length() > 80) {
            throw ApiException.outOfRange("note", "Keep the note under 80 characters.");
        }
        jdbc.update("INSERT INTO climb_log (id, user_id, occurred_on, metres, note, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), userId, Date.valueOf(on), metres, clean, Timestamp.from(Instant.now()));
        return settle(userId, today);
    }

    @Transactional
    public void deleteClimb(UUID userId, UUID id) {
        if (jdbc.update("DELETE FROM climb_log WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("That climb");
        }
    }

    /** Pays camps and the summit reached so far. Called on every look and after each day closes. */
    @Transactional
    public PointsResult settle(UUID userId, LocalDate today) {
        Object[] row = activeRow(userId);
        if (row == null) {
            return support.none(userId);
        }
        UUID id = (UUID) row[0];
        Mountain m = mountain((String) row[1]);
        int climbed = metrics.climbMetres(userId, (LocalDate) row[2], today);
        List<PointsResult> paid = new ArrayList<>();
        for (int i = 0; i < m.camps().size(); i++) {
            Camp c = m.camps().get(i);
            if (climbed >= c.metres()) {
                paid.add(support.payOnce(userId, today, "EXPEDITION_CAMP", SOURCE, id,
                        m.name() + ": reached " + c.name(), "exp-camp:" + id + ":" + i));
            }
        }
        if (climbed >= m.metres()) {
            jdbc.update("UPDATE expedition_run SET status = 'DONE', finished_on = ? WHERE id = ? AND status = 'ACTIVE'",
                    Date.valueOf(today), id);
            paid.add(support.payOnce(userId, today, "EXPEDITION_SUMMIT", SOURCE, id, m.name() + ": summit!", "exp-summit:" + id));
        }
        return AdventureSupport.combine(userId, paid, support);
    }

    @Override
    @Transactional
    public void onDayClosed(UUID userId, LocalDate closedDate) {
        settle(userId, closedDate);
    }

    static Mountain mountain(String key) {
        return MOUNTAINS.stream().filter(m -> m.key().equals(key)).findFirst()
                .orElseThrow(() -> ApiException.notFound("That expedition"));
    }

    private Active active(UUID userId, LocalDate today) {
        Object[] row = activeRow(userId);
        if (row == null) {
            return null;
        }
        Mountain m = mountain((String) row[1]);
        LocalDate started = (LocalDate) row[2];
        int climbed = metrics.climbMetres(userId, started, today);
        Camp next = m.camps().stream().filter(c -> c.metres() > climbed).findFirst().orElse(null);
        int reached = (int) m.camps().stream().filter(c -> c.metres() <= climbed).count();
        return new Active((UUID) row[0], m, started, Math.min(climbed, m.metres()),
                (int) Math.min(100, Math.floor(climbed * 100.0 / m.metres())), next, reached,
                ChronoUnit.DAYS.between(started, today) + 1);
    }

    private Object[] activeRow(UUID userId) {
        List<Object[]> rows = jdbc.query(
                "SELECT id, expedition_key, started_on FROM expedition_run WHERE user_id = ? AND status = 'ACTIVE'",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getString(2), rs.getDate(3).toLocalDate()}, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
