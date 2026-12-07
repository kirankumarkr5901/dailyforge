package com.dailyforge.nutrition.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.nutrition.domain.NutritionHistoryService.Metric;
import java.sql.Date;
import java.time.LocalDate;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * When each daily target changed, so the nutrition history shows every day against the
 * target it had then (owner request). A change applies from the user's today. The first
 * change also keeps the value it replaced, dated {@link #BEFORE_TRACKING}, so the days
 * before it keep their old target.
 */
@Service
public class TargetHistoryService {

    /** Stands for "from the beginning": earlier than any day with data. */
    static final LocalDate BEFORE_TRACKING = LocalDate.of(2000, 1, 1);

    private final JdbcTemplate jdbc;
    private final DayService dayService;
    private final IdentityService identity;

    public TargetHistoryService(JdbcTemplate jdbc, DayService dayService, IdentityService identity) {
        this.jdbc = jdbc;
        this.dayService = dayService;
        this.identity = identity;
    }

    /** Records a target going from {@code before} to {@code after}, from today on. */
    public void record(UUID userId, Metric metric, int before, int after) {
        if (before == after) {
            return;
        }
        LocalDate today = dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
        if (changes(userId, metric).isEmpty()) {
            insert(userId, metric, BEFORE_TRACKING, before);
        }
        // Checked, not caught: a failed insert would abort the whole PostgreSQL transaction.
        int updated = jdbc.update(
                "UPDATE target_history SET target_value = ? WHERE user_id = ? AND metric = ? AND effective_on = ?",
                after, userId, metric.name(), Date.valueOf(today));
        if (updated == 0) {
            insert(userId, metric, today, after);
        }
    }

    /** The target {@code metric} had on {@code date}: {@code current} if it never changed. */
    public int targetOn(UUID userId, Metric metric, LocalDate date, int current) {
        var then = changes(userId, metric).floorEntry(date);
        return then == null ? current : then.getValue();
    }

    /** The target from each change on, oldest first; empty if it never changed. */
    public NavigableMap<LocalDate, Integer> changes(UUID userId, Metric metric) {
        NavigableMap<LocalDate, Integer> out = new TreeMap<>();
        jdbc.query(
                "SELECT effective_on, target_value FROM target_history WHERE user_id = ? AND metric = ?",
                rs -> {
                    out.put(rs.getDate(1).toLocalDate(), rs.getInt(2));
                },
                userId, metric.name());
        return out;
    }

    private void insert(UUID userId, Metric metric, LocalDate on, int value) {
        jdbc.update(
                "INSERT INTO target_history (user_id, metric, effective_on, target_value) VALUES (?, ?, ?, ?)",
                userId, metric.name(), Date.valueOf(on), value);
    }
}
