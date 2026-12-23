package com.dailyforge.spend.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.points.domain.PointsRuleConfigService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The penalties and adventure payouts the user can change in Settings (owner decision 2026-12-12: start small,
 * keep them editable). A change is written as the user's own override row in
 * {@code points_rule_config}, so the system default stays untouched.
 */
@Service
public class PointCostsService {

    /** One editable number: which rule, which field of it, and the bounds it may take. */
    public record Cost(String ruleCode, String field, String label, String unit, int min, int max, int value, int defaultValue) {}

    private record Editable(String ruleCode, String field, String label, String unit, int min, int max) {}

    private static final List<Editable> EDITABLE = List.of(
            new Editable("GYM_MISSED", "points", "Missed gym day", "pts", 0, 500),
            new Editable("GYM_SKIP", "points", "Paid skip", "pts", 0, 500),
            new Editable("GYM_SKIP", "freePerWeek", "Free rest swaps a week", "", 0, 7),
            new Editable("GOAL_MISSED", "percent", "Missed goal deadline", "% of payout", 0, 100),
            new Editable("GOAL_CHECKPOINT", "points", "Year goal checkpoint", "pts", 0, 1000),
            new Editable("DARE_DONE", "points", "Weekend dare done", "pts", 0, 1000),
            new Editable("MYSTERY_FINISHER", "points", "Mystery finisher done", "pts", 0, 1000),
            new Editable("CAMPAIGN_CHAPTER", "points", "Campaign chapter", "pts", 0, 1000),
            new Editable("BOUNTY", "points", "Weekly bounty", "pts", 0, 1000),
            new Editable("BOUNTY_ALL", "points", "All three bounties", "pts", 0, 1000),
            new Editable("COMEBACK", "points", "Comeback quest", "pts", 0, 1000),
            new Editable("GAUNTLET_DONE", "points", "Gauntlet challenge finished", "pts", 0, 1000),
            new Editable("GAUNTLET_BEST", "points", "Gauntlet personal best", "pts", 0, 1000),
            new Editable("BUCKET_DONE", "points", "Bucket list item", "pts", 0, 1000),
            new Editable("EVENT_DONE", "points", "Seasonal event finished", "pts", 0, 5000),
            new Editable("EXERCISE_CHALLENGE", "finishPoints", "30-day exercise challenge finished", "pts", 0, 5000),
            new Editable("TREAT_MEAL", "points", "Treat meal price", "pts", 0, 2000),
            new Editable("TREAT_MEAL", "extraKcal", "Treat meal extra calories", "kcal", 0, 2000),
            new Editable("WANT_RATE", "rupeesPerPoint", "Want list: rupees for 1 point", "₹", 1, 1000));

    private final JdbcTemplate jdbc;
    private final PointsRuleConfigService rules;
    private final ObjectMapper objectMapper;

    public PointCostsService(JdbcTemplate jdbc, PointsRuleConfigService rules, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.rules = rules;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<Cost> list(UUID userId) {
        return EDITABLE.stream()
                .map(e -> new Cost(e.ruleCode(), e.field(), e.label(), e.unit(), e.min(), e.max(),
                        rules.get(e.ruleCode(), userId).getInt(e.field()),
                        rules.getSystemDefault(e.ruleCode()).getInt(e.field())))
                .toList();
    }

    @Transactional
    public List<Cost> set(UUID userId, String ruleCode, String field, int value) {
        Editable e = EDITABLE.stream().filter(x -> x.ruleCode().equals(ruleCode) && x.field().equals(field)).findFirst()
                .orElseThrow(() -> ApiException.notFound("That setting"));
        if (value < e.min() || value > e.max()) {
            throw ApiException.outOfRange("value", "Pick between " + e.min() + " and " + e.max() + ".");
        }
        List<String> own = jdbc.query("SELECT config_json FROM points_rule_config WHERE user_id = ? AND rule_code = ?",
                (rs, i) -> rs.getString(1), userId, ruleCode);
        String base = own.isEmpty()
                ? jdbc.queryForObject("SELECT config_json FROM points_rule_config WHERE user_id IS NULL AND rule_code = ?",
                        String.class, ruleCode)
                : own.get(0);
        ObjectNode node = (ObjectNode) objectMapper.readTree(base);
        node.put(field, value);
        String json = objectMapper.writeValueAsString(node);
        Timestamp now = Timestamp.from(Instant.now());
        if (own.isEmpty()) {
            jdbc.update(
                    "INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) "
                            + "SELECT ?, ?, rule_code, ?, enabled, description, ?, ? FROM points_rule_config WHERE user_id IS NULL AND rule_code = ?",
                    UUID.randomUUID(), userId, json, now, now, ruleCode);
        } else {
            jdbc.update("UPDATE points_rule_config SET config_json = ?, updated_at = ? WHERE user_id = ? AND rule_code = ?",
                    json, now, userId, ruleCode);
        }
        return list(userId);
    }
}
