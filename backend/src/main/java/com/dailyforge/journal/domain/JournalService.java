package com.dailyforge.journal.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.ReconcileScope;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The journal: one entry per day, a free note plus "One win today?" and a gratitude line.
 * Private by design (owner decision): nothing here is ever sent to the AI.
 *
 * <p>An entry of {@link #DEFAULT_MIN_CHARS}+ characters written on its day or the day
 * after pays {@code JOURNAL_DAY} points. Older days can still be written and edited;
 * they just don't pay.
 */
@Service
public class JournalService {

    public static final int DEFAULT_MIN_CHARS = 20;
    public static final int MAX_NOTE = 5000;
    public static final int MAX_LINE = 300;
    public static final int MAX_PAGE = 60;

    /**
     * {@code mood} 1 (Ash) to 5 (On fire), or null; {@code guided} once tonight's-page
     * questions are finished; {@code sticker} is picked then (see {@link JournalGuideService}).
     */
    public record Entry(
            LocalDate date, String note, String win, String grateful, boolean earned, Instant updatedAt,
            Integer mood, boolean guided, String sticker) {}

    /** One answered question, stored for the Sunday page's patterns. */
    public record Answer(String kind, String subject, String question, String answer, String note) {}

    public record Write(Entry entry, PointsResult points) {}

    private final JdbcTemplate jdbc;
    private final PointsService points;
    private final PointsRuleConfigService ruleConfigs;
    private final DayService dayService;
    private final IdentityService identity;

    public JournalService(
            JdbcTemplate jdbc,
            PointsService points,
            PointsRuleConfigService ruleConfigs,
            DayService dayService,
            IdentityService identity) {
        this.jdbc = jdbc;
        this.points = points;
        this.ruleConfigs = ruleConfigs;
        this.dayService = dayService;
        this.identity = identity;
    }

    /** Characters that count toward the minimum: the three fields, trimmed. */
    static int chars(String note, String win, String grateful) {
        return trim(note).length() + trim(win).length() + trim(grateful).length();
    }

    @Transactional(readOnly = true)
    public Optional<Entry> get(UUID userId, LocalDate date) {
        List<Entry> rows = query(
                "SELECT * FROM journal_entry WHERE user_id = ? AND entry_date = ?", userId, date);
        return rows.stream().findFirst();
    }

    /** Newest first, before {@code before} (exclusive; null for from today), optionally matching {@code q}. */
    @Transactional(readOnly = true)
    public List<Entry> list(UUID userId, LocalDate before, String q, int limit) {
        int size = Math.max(1, Math.min(MAX_PAGE, limit));
        StringBuilder sql = new StringBuilder("SELECT * FROM journal_entry WHERE user_id = ?");
        List<Object> args = new ArrayList<>(List.of(userId));
        if (before != null) {
            sql.append(" AND entry_date < ?");
            args.add(before);
        }
        String term = trim(q).toLowerCase(Locale.ROOT);
        if (!term.isEmpty()) {
            String like = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            sql.append(" AND (LOWER(note) LIKE ? ESCAPE '\\' OR LOWER(win) LIKE ? ESCAPE '\\' OR LOWER(grateful) LIKE ? ESCAPE '\\')");
            args.add(like);
            args.add(like);
            args.add(like);
        }
        sql.append(" ORDER BY entry_date DESC LIMIT ").append(size);
        return query(sql.toString(), args.toArray());
    }

    /** Writes the day's entry; all three fields empty deletes it. */
    @Transactional
    public Write save(UUID userId, LocalDate date, String note, String win, String grateful) {
        ZoneId zone = zone(userId);
        if (dayService.isFuture(date, zone)) {
            throw ApiException.outOfRange("date", "You can't write an entry for a day that hasn't happened yet.");
        }
        String n = trim(note);
        String w = trim(win);
        String g = trim(grateful);
        if (n.length() > MAX_NOTE) {
            throw ApiException.outOfRange("note", "Keep the note under " + MAX_NOTE + " characters.");
        }
        if (w.length() > MAX_LINE || g.length() > MAX_LINE) {
            throw ApiException.outOfRange("win", "Keep each prompt under " + MAX_LINE + " characters.");
        }
        Optional<Entry> before = get(userId, date);
        if (n.isEmpty() && w.isEmpty() && g.isEmpty() && before.map(Entry::guided).orElse(false)) {
            // A sealed page is never blanked by a save (an older app could send its empty
            // editor over it); deleting the day is how it goes.
            return new Write(before.get(), points.nothing(userId));
        }
        if (n.isEmpty() && w.isEmpty() && g.isEmpty()
                && before.map(e -> e.mood() == null && !e.guided()).orElse(true)) {
            return new Write(null, delete(userId, date));
        }
        LocalDate today = dayService.today(zone);
        boolean counts = chars(n, w, g) >= minChars();
        Timestamp now = Timestamp.from(Instant.now());
        if (before.isPresent()) {
            // first_written_on is set once, the first time the entry is long enough to count.
            jdbc.update(
                    "UPDATE journal_entry SET note = ?, win = ?, grateful = ?, updated_at = ?, "
                            + "first_written_on = COALESCE(first_written_on, ?) WHERE user_id = ? AND entry_date = ?",
                    n, w, g, now, counts ? today : null, userId, date);
        } else {
            jdbc.update(
                    "INSERT INTO journal_entry (user_id, entry_date, note, win, grateful, first_written_on, created_at, updated_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    userId, date, n, w, g, counts ? today : null, now, now);
        }
        PointsResult paid = points.reconcile(userId, new ReconcileScope.JournalDay(userId, date));
        return new Write(get(userId, date).orElseThrow(), paid);
    }

    /** Tonight's mood, saved on its own tap. Pays nothing by itself. */
    @Transactional
    public Entry setMood(UUID userId, LocalDate date, Integer mood) {
        if (dayService.isFuture(date, zone(userId))) {
            throw ApiException.outOfRange("date", "You can't write an entry for a day that hasn't happened yet.");
        }
        if (mood != null && (mood < 1 || mood > 5)) {
            throw ApiException.outOfRange("mood", "Pick a flame from 1 to 5.");
        }
        Timestamp now = Timestamp.from(Instant.now());
        if (get(userId, date).isPresent()) {
            jdbc.update("UPDATE journal_entry SET mood = ?, updated_at = ? WHERE user_id = ? AND entry_date = ?",
                    mood, now, userId, date);
        } else {
            jdbc.update("INSERT INTO journal_entry (user_id, entry_date, note, win, grateful, mood, created_at, updated_at) "
                    + "VALUES (?, ?, '', '', '', ?, ?, ?)", userId, date, mood, now, now);
        }
        return get(userId, date).orElseThrow();
    }

    /**
     * Finishes tonight's page: the note written from the answers goes after anything
     * already written, the win and sticker are set, the answers are kept, and the day
     * pays its points like any written entry. Once per day.
     */
    @Transactional
    public Write finishGuided(UUID userId, LocalDate date, int mood, String writtenNote, String win, String sticker,
            List<Answer> answers) {
        ZoneId zone = zone(userId);
        Entry entry = setMood(userId, date, mood);
        if (entry.guided()) {
            throw ApiException.outOfRange("date", "Tonight's page is already sealed. Keep writing below it instead.");
        }
        String note = entry.note().isBlank() ? writtenNote : entry.note() + "\n\n" + writtenNote;
        if (note.length() > MAX_NOTE) {
            note = note.substring(0, MAX_NOTE);
        }
        String w = entry.win().isBlank() ? limit(win, MAX_LINE) : entry.win();
        jdbc.update("UPDATE journal_entry SET note = ?, win = ?, sticker = ?, guided_done = TRUE, updated_at = ?, "
                        + "first_written_on = COALESCE(first_written_on, ?) WHERE user_id = ? AND entry_date = ?",
                note, w, sticker, Timestamp.from(Instant.now()), dayService.today(zone), userId, date);
        jdbc.update("DELETE FROM journal_answer WHERE user_id = ? AND entry_date = ?", userId, date);
        int position = 0;
        for (Answer a : answers) {
            jdbc.update("INSERT INTO journal_answer (user_id, entry_date, position, kind, subject, question, answer, note) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    userId, date, position++, a.kind(), limit(a.subject(), 120), limit(a.question(), 200),
                    limit(a.answer(), 80), a.note() == null || a.note().isBlank() ? null : limit(a.note(), 300));
        }
        PointsResult paid = points.reconcile(userId, new ReconcileScope.JournalDay(userId, date));
        return new Write(get(userId, date).orElseThrow(), paid);
    }

    private static String limit(String s, int max) {
        String t = trim(s);
        return t.length() > max ? t.substring(0, max) : t;
    }

    @Transactional
    public PointsResult delete(UUID userId, LocalDate date) {
        jdbc.update("DELETE FROM journal_entry WHERE user_id = ? AND entry_date = ?", userId, date);
        return points.reconcile(userId, new ReconcileScope.JournalDay(userId, date));
    }

    private int minChars() {
        return JournalDayReconciliationCalculator.minChars(
                ruleConfigs.getSystemDefault(JournalDayReconciliationCalculator.RULE_CODE).getIntOrNull("minChars"));
    }

    private ZoneId zone(UUID userId) {
        return identity.zoneOf(userId);
    }

    private List<Entry> query(String sql, Object... args) {
        int min = minChars();
        return jdbc.queryForList(sql, args).stream().map(r -> toEntry(r, min)).toList();
    }

    private static Entry toEntry(Map<String, Object> r, int minChars) {
        LocalDate date = toDate(r.get("entry_date"));
        LocalDate first = toDate(r.get("first_written_on"));
        String note = (String) r.get("note");
        String win = (String) r.get("win");
        String grateful = (String) r.get("grateful");
        boolean guided = Boolean.TRUE.equals(r.get("guided_done"));
        boolean earned = first != null && !first.isAfter(date.plusDays(1)) && (guided || chars(note, win, grateful) >= minChars);
        Object updated = r.get("updated_at");
        Instant updatedAt = updated instanceof Timestamp t ? t.toInstant()
                : updated instanceof java.time.OffsetDateTime o ? o.toInstant() : null;
        Integer mood = r.get("mood") instanceof Number m ? m.intValue() : null;
        return new Entry(date, note, win, grateful, earned, updatedAt, mood, guided, (String) r.get("sticker"));
    }

    private static LocalDate toDate(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof java.sql.Date d ? d.toLocalDate() : (LocalDate) value;
    }

    private static String trim(String s) {
        return s == null ? "" : s.strip();
    }
}
