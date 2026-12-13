package com.dailyforge.journal.domain;

import com.dailyforge.points.domain.DesiredEntry;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.ReconcileScope;
import com.dailyforge.points.domain.ReconciliationCalculator;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * A day whose journal entry counts (long enough, and first written on that day or the
 * day after) holds one {@code JOURNAL_DAY} entry; any other day, none. Emptying the entry
 * takes the points back; editing it later keeps them.
 */
@Component
public class JournalDayReconciliationCalculator implements ReconciliationCalculator<ReconcileScope.JournalDay> {

    public static final String SOURCE_TYPE = "JOURNAL_DAY";
    public static final String RULE_CODE = "JOURNAL_DAY";

    private final JdbcTemplate jdbc;
    private final PointsRuleConfigService ruleConfigs;

    public JournalDayReconciliationCalculator(JdbcTemplate jdbc, PointsRuleConfigService ruleConfigs) {
        this.jdbc = jdbc;
        this.ruleConfigs = ruleConfigs;
    }

    public static UUID sourceIdFor(UUID userId, LocalDate date) {
        return UUID.nameUUIDFromBytes(("journal-day:" + userId + ":" + date).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public Class<ReconcileScope.JournalDay> scopeType() {
        return ReconcileScope.JournalDay.class;
    }

    @Override
    public String sourceType() {
        return SOURCE_TYPE;
    }

    @Override
    public List<DesiredEntry> desiredEntries(ReconcileScope.JournalDay scope) {
        var config = ruleConfigs.getSystemDefault(RULE_CODE);
        int amount = config.enabled() ? config.getInt("points") : 0;
        if (amount <= 0) {
            return List.of();
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT note, win, grateful, first_written_on, guided_done FROM journal_entry WHERE user_id = ? AND entry_date = ?",
                scope.userId(), scope.date());
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<String, Object> r = rows.get(0);
        LocalDate first = toDate(r.get("first_written_on"));
        int chars = JournalService.chars((String) r.get("note"), (String) r.get("win"), (String) r.get("grateful"));
        boolean guided = Boolean.TRUE.equals(r.get("guided_done"));
        if (first == null || first.isAfter(scope.date().plusDays(1))
                || (!guided && chars < minChars(config.getIntOrNull("minChars")))) {
            return List.of();
        }
        return List.of(new DesiredEntry(
                scope.date(),
                PointsCategory.JOURNAL,
                RULE_CODE,
                amount,
                SOURCE_TYPE,
                sourceIdFor(scope.userId(), scope.date()),
                "Journal entry"));
    }

    @Override
    public Set<UUID> sourceIdsInScope(ReconcileScope.JournalDay scope) {
        return Set.of(sourceIdFor(scope.userId(), scope.date()));
    }

    static int minChars(Integer configured) {
        return configured == null ? JournalService.DEFAULT_MIN_CHARS : configured;
    }

    private static LocalDate toDate(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        return (LocalDate) value;
    }
}
