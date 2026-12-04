package com.dailyforge.export;

import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Everything the user logged, as one Excel file with a tab per area (owner request: a
 * backup, and something to share with a coach). Only the user's own rows; deleted rows
 * and internal columns (ids, versions, keys) are left out.
 */
@Service
public class ExportService {

    /** Columns that mean nothing outside the app. */
    private static final Set<String> HIDDEN = Set.of(
            "id", "user_id", "version", "deleted_at", "updated_at", "idempotency_key", "sort_order", "reversed");

    private final JdbcTemplate jdbc;

    public ExportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public byte[] export(UUID userId) {
        List<XlsxWriter.Sheet> sheets = new ArrayList<>();
        sheets.add(query("Workouts",
                "SELECT sess.occurred_on AS date, e.name AS exercise, ws.set_number AS set_no, "
                        + "ws.total_weight_kg AS weight_kg, ws.added_weight AS added_weight_kg, ws.weight_mode, "
                        + "ws.reps AS amount, e.measure AS unit "
                        + "FROM workout_set ws JOIN workout_session sess ON sess.id = ws.session_id "
                        + "JOIN exercise e ON e.id = ws.exercise_id "
                        + "WHERE sess.user_id = ? AND ws.deleted_at IS NULL "
                        + "ORDER BY sess.occurred_on, ws.logged_at, ws.set_number",
                userId));
        sheets.add(table("Runs", "run", "occurred_on", userId));
        sheets.add(table("Food log", "protein_log", "occurred_on, created_at", userId));
        sheets.add(table("Weight & measurements", "body_metric", "occurred_on", userId));
        sheets.add(table("Scale readings", "body_scale_reading", "measured_on", userId));
        sheets.add(table("Steps", "daily_steps", "occurred_on", userId));
        sheets.add(table("Water", "water_log", "occurred_on", userId));
        sheets.add(query("Habits",
                "SELECT hl.occurred_on AS date, h.name AS habit, hl.state "
                        + "FROM habit_log hl JOIN habit h ON h.id = hl.habit_id "
                        + "WHERE h.user_id = ? ORDER BY hl.occurred_on, h.name",
                userId));
        sheets.add(query("Activities",
                "SELECT a.occurred_on AS date, t.name AS activity, a.count, a.note "
                        + "FROM activity_log a JOIN activity_type t ON t.id = a.activity_type_id "
                        + "WHERE a.user_id = ? ORDER BY a.occurred_on",
                userId));
        sheets.add(table("Mobility", "mobility_log", "occurred_on", userId));
        sheets.add(table("Journal", "journal_entry", "entry_date", userId));
        sheets.add(query("Points",
                "SELECT occurred_on AS date, category, amount, description "
                        + "FROM points_entry WHERE user_id = ? ORDER BY occurred_on, created_at",
                userId));
        return XlsxWriter.write(sheets);
    }

    private XlsxWriter.Sheet table(String name, String table, String orderBy, UUID userId) {
        return query(name, "SELECT * FROM " + table + " WHERE user_id = ? ORDER BY " + orderBy, userId);
    }

    private XlsxWriter.Sheet query(String name, String sql, UUID userId) {
        List<String> header = new ArrayList<>();
        List<List<Object>> rows = new ArrayList<>();
        jdbc.query(sql, (ResultSetExtractor<Void>) rs -> {
            ResultSetMetaData md = rs.getMetaData();
            List<Integer> shown = new ArrayList<>();
            int deletedAt = -1;
            for (int c = 1; c <= md.getColumnCount(); c++) {
                String col = md.getColumnLabel(c).toLowerCase();
                if (col.equals("deleted_at")) {
                    deletedAt = c;
                }
                if (!HIDDEN.contains(col) && !col.endsWith("_id")) {
                    shown.add(c);
                    header.add(label(col));
                }
            }
            while (rs.next()) {
                if (deletedAt > 0 && rs.getObject(deletedAt) != null) {
                    continue;
                }
                List<Object> row = new ArrayList<>();
                for (int c : shown) {
                    row.add(value(rs, c));
                }
                rows.add(row);
            }
            return null;
        }, userId);
        return new XlsxWriter.Sheet(name, header, rows);
    }

    private static Object value(ResultSet rs, int c) throws SQLException {
        Object v = rs.getObject(c);
        if (v == null) return null;
        if (v instanceof java.sql.Date d) return d.toLocalDate().toString();
        if (v instanceof java.sql.Timestamp t) return t.toInstant().toString();
        if (v instanceof java.time.OffsetDateTime t) return t.toInstant().toString();
        if (v instanceof Boolean b) return b ? "yes" : "no";
        if (v instanceof Number) return v;
        return v.toString();
    }

    /** "occurred_on" → "Occurred on". */
    static String label(String column) {
        String s = column.replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
