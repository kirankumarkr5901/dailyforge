package com.dailyforge.adventure.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** What every adventure service needs: the user's today, and paying a reward exactly once. */
@Component
public class AdventureSupport {

    private final JdbcTemplate jdbc;
    private final PointsService points;
    private final PointsRuleConfigService rules;
    private final DayService dayService;
    private final IdentityService identity;

    public AdventureSupport(
            JdbcTemplate jdbc, PointsService points, PointsRuleConfigService rules, DayService dayService, IdentityService identity) {
        this.jdbc = jdbc;
        this.points = points;
        this.rules = rules;
        this.dayService = dayService;
        this.identity = identity;
    }

    public ZoneId zone(UUID userId) {
        return dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
    }

    public LocalDate today(UUID userId) {
        return dayService.today(zone(userId));
    }

    /** The points a rule pays, from the user's own setting or the default. */
    public int rulePoints(String ruleCode, UUID userId) {
        return rules.get(ruleCode, userId).getInt("points");
    }

    /**
     * Pays a rule's points once per key. An earlier payment that was taken back (an item
     * reopened) lets it pay again under a fresh key. Checked before inserting, so a
     * repeat never reaches the ledger (a failed insert would abort a PostgreSQL transaction).
     */
    public PointsResult payOnce(UUID userId, LocalDate on, String ruleCode, String sourceType, UUID sourceId,
                                String description, String key) {
        List<Boolean> earlier = jdbc.query(
                "SELECT reversed FROM points_entry WHERE user_id = ? AND reverses_id IS NULL "
                        + "AND (idempotency_key = ? OR idempotency_key LIKE ?)",
                (rs, i) -> rs.getBoolean(1), userId, key, key + ":%");
        int amount = rulePoints(ruleCode, userId);
        if (earlier.contains(Boolean.FALSE) || amount <= 0) {
            return none(userId);
        }
        String fresh = earlier.isEmpty() ? key : key + ":" + earlier.size();
        return points.award(new AwardCommand(
                userId, on, PointsCategory.GOAL, ruleCode, amount, sourceType, sourceId, description, fresh));
    }

    /** Whether a key has been paid and not taken back. */
    public boolean paid(UUID userId, String key) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM points_entry WHERE user_id = ? AND reverses_id IS NULL AND reversed = FALSE "
                        + "AND (idempotency_key = ? OR idempotency_key LIKE ?)",
                Integer.class, userId, key, key + ":%");
        return n != null && n > 0;
    }

    public PointsResult none(UUID userId) {
        return new PointsResult(List.of(), 0, points.snapshot(userId, zone(userId)).total(), List.of());
    }

    public static PointsResult combine(UUID userId, List<PointsResult> results, AdventureSupport support) {
        List<PointsResult> paid = results.stream().filter(r -> r.delta() != 0).toList();
        return paid.isEmpty() ? support.none(userId) : PointsResult.combine(paid);
    }

    public void reverse(String sourceType, UUID sourceId, String reason) {
        points.reverseBySource(sourceType, sourceId, reason);
    }
}
