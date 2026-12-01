package com.dailyforge.workout.domain;

import com.dailyforge.points.domain.DesiredEntry;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.ReconcileScope;
import com.dailyforge.points.domain.ReconciliationCalculator;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The spare-exercise bonus (owner request): on a day, each exercise from the plan's Spare
 * list (day 0) that isn't on that session's own day and has at least one live set earns
 * {@code points}, for the first {@code maxPerDay} of them in the order they were started.
 * Entries are keyed by slot (first, second, third spare of the day), so deleting a set
 * hands the bonus to whatever spare is left rather than leaving a stale one behind.
 */
@Component
public class SpareDayReconciliationCalculator implements ReconciliationCalculator<ReconcileScope.SpareDay> {

    public static final String SOURCE_TYPE = "SPARE_EXERCISE";
    public static final String RULE_CODE = "SPARE_EXERCISE";
    /** Slots kept in scope even past the max, so lowering the max takes extras back. */
    static final int MAX_SLOTS = 10;

    private final JdbcTemplate jdbc;
    private final PointsRuleConfigService ruleConfigs;

    public SpareDayReconciliationCalculator(JdbcTemplate jdbc, PointsRuleConfigService ruleConfigs) {
        this.jdbc = jdbc;
        this.ruleConfigs = ruleConfigs;
    }

    static UUID sourceIdFor(UUID userId, LocalDate date, int slot) {
        return UUID.nameUUIDFromBytes(("spare-day:" + userId + ":" + date + ":" + slot).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Class<ReconcileScope.SpareDay> scopeType() {
        return ReconcileScope.SpareDay.class;
    }

    @Override
    public String sourceType() {
        return SOURCE_TYPE;
    }

    @Override
    public List<DesiredEntry> desiredEntries(ReconcileScope.SpareDay scope) {
        var config = ruleConfigs.getSystemDefault(RULE_CODE);
        int points = config.enabled() ? config.getInt("points") : 0;
        Integer configuredMax = config.getIntOrNull("maxPerDay");
        int max = Math.min(MAX_SLOTS, configuredMax == null ? 3 : configuredMax);
        if (points <= 0 || max <= 0) {
            return List.of();
        }
        // Spare exercises logged that day: on the plan's Spare list (day 0) and not on the
        // session's own day; the one started first comes first.
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT ws.exercise_id AS exercise_id, e.name AS name, MIN(ws.logged_at) AS first_at
                  FROM workout_session s
                  JOIN workout_set ws ON ws.session_id = s.id AND ws.deleted_at IS NULL
                  JOIN plan_exercise spare ON spare.plan_id = s.plan_id AND spare.day_index = 0
                       AND spare.exercise_id = ws.exercise_id
                  JOIN exercise e ON e.id = ws.exercise_id
                 WHERE s.user_id = ? AND s.occurred_on = ? AND s.plan_id IS NOT NULL
                   AND NOT EXISTS (SELECT 1 FROM plan_exercise d
                                    WHERE d.plan_id = s.plan_id AND d.day_index = s.day_index
                                      AND d.exercise_id = ws.exercise_id)
                 GROUP BY ws.exercise_id, e.name
                 ORDER BY MIN(ws.logged_at), e.name
                """,
                scope.userId(), scope.date());
        Set<Object> seen = new LinkedHashSet<>();
        List<DesiredEntry> desired = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            if (desired.size() == max) {
                break;
            }
            if (!seen.add(r.get("exercise_id"))) {
                continue;
            }
            desired.add(new DesiredEntry(
                    scope.date(),
                    PointsCategory.WORKOUT,
                    RULE_CODE,
                    points,
                    SOURCE_TYPE,
                    sourceIdFor(scope.userId(), scope.date(), desired.size() + 1),
                    "Spare exercise — " + r.get("name")));
        }
        return desired;
    }

    @Override
    public Set<UUID> sourceIdsInScope(ReconcileScope.SpareDay scope) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (int slot = 1; slot <= MAX_SLOTS; slot++) {
            ids.add(sourceIdFor(scope.userId(), scope.date(), slot));
        }
        return ids;
    }
}
