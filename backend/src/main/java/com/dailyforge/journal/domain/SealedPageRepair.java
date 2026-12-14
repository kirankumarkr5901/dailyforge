package com.dailyforge.journal.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts back the words of sealed pages that a bug emptied (2026-12-13): after sealing, the
 * Journal page kept its editor's empty fields, and switching days "saved" them over the
 * page. The tapped answers were kept, so each page is written again from them. Only a
 * sealed page with no words, no win and no gratitude line is touched, so it runs safely
 * on every start and does nothing once there is nothing to repair.
 */
@Component
public class SealedPageRepair {

    private static final Logger log = LoggerFactory.getLogger(SealedPageRepair.class);
    private static final String[] MOOD_WORDS = {"drained", "low", "okay", "good", "on fire"};
    private static final String HOW = "How did it feel?";

    private final JdbcTemplate jdbc;

    public SealedPageRepair(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void repair() {
        List<Map<String, Object>> pages = jdbc.queryForList(
                "SELECT user_id, entry_date, mood FROM journal_entry WHERE guided_done = TRUE "
                        + "AND note = '' AND win = '' AND grateful = ''");
        int fixed = 0;
        for (Map<String, Object> p : pages) {
            UUID user = (UUID) p.get("user_id");
            LocalDate date = toDate(p.get("entry_date"));
            Integer mood = p.get("mood") instanceof Number n ? n.intValue() : null;
            List<Map<String, Object>> answers = jdbc.queryForList(
                    "SELECT kind, question, answer, note FROM journal_answer WHERE user_id = ? AND entry_date = ? ORDER BY position",
                    user, date);
            if (answers.isEmpty()) {
                continue;
            }
            String[] written = write(mood, answers);
            jdbc.update("UPDATE journal_entry SET note = ?, win = ? WHERE user_id = ? AND entry_date = ?",
                    written[0], written[1], user, date);
            fixed++;
        }
        if (fixed > 0) {
            log.info("Rewrote {} sealed journal page(s) from their answers", fixed);
        }
    }

    /** {note, win} from the answers, close to how sealing words them. */
    static String[] write(Integer mood, List<Map<String, Object>> answers) {
        List<String> lines = new ArrayList<>();
        if (mood != null && mood >= 1 && mood <= 5) {
            lines.add("Felt " + MOOD_WORDS[mood - 1] + " tonight.");
        }
        String win = "";
        for (Map<String, Object> a : answers) {
            String kind = (String) a.get("kind");
            String question = ((String) a.get("question")).strip();
            String answer = ((String) a.get("answer")).strip();
            String note = a.get("note") == null ? "" : ((String) a.get("note")).strip();
            if ("WIN".equals(kind)) {
                win = "Something else".equals(answer) && !note.isEmpty() ? note : answer;
                lines.add("Win: " + win + ".");
                continue;
            }
            String line;
            if (question.endsWith(HOW)) {
                String what = question.substring(0, question.length() - HOW.length()).strip();
                if (what.endsWith(".")) what = what.substring(0, what.length() - 1);
                line = what + ", felt " + answer.toLowerCase(Locale.ROOT) + ".";
            } else {
                line = question + " " + answer + ".";
            }
            if (!note.isEmpty() && !note.equals(answer)) {
                String n = note.endsWith(".") || note.endsWith("!") || note.endsWith("?") ? note : note + ".";
                line += " " + Character.toUpperCase(n.charAt(0)) + n.substring(1);
            }
            lines.add(line);
        }
        return new String[] {String.join(" ", lines), win.length() > 300 ? win.substring(0, 300) : win};
    }

    private static LocalDate toDate(Object value) {
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        return (LocalDate) value;
    }
}
