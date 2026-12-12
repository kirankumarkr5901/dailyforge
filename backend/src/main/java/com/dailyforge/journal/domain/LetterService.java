package com.dailyforge.journal.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Letters to future you (fun idea 7, owner decisions 2026-12-12): written on the Journal
 * page, locked from 1 week to 5 years ahead. Until its day a letter shows only when it
 * opens; on the day a push says it is ready and Home shows it until it is read. Private,
 * like the journal: never sent to the AI.
 */
@Service
public class LetterService {

    public record Letter(UUID id, LocalDate writtenOn, LocalDate openOn, boolean ready, boolean opened, String body) {}

    private record Row(UUID id, String body, LocalDate writtenOn, LocalDate openOn, Instant openedAt) {}

    private final JdbcTemplate jdbc;
    private final DayService dayService;
    private final IdentityService identity;

    public LetterService(JdbcTemplate jdbc, DayService dayService, IdentityService identity) {
        this.jdbc = jdbc;
        this.dayService = dayService;
        this.identity = identity;
    }

    /** Every letter, soonest to open first. A locked letter comes without its words. */
    @Transactional(readOnly = true)
    public List<Letter> list(UUID userId) {
        LocalDate today = today(userId);
        return rows(userId).stream().map(r -> view(r, today)).toList();
    }

    /** Letters whose day has come and that have not been read yet: what Home shows. */
    @Transactional(readOnly = true)
    public List<Letter> ready(UUID userId) {
        return list(userId).stream().filter(l -> l.ready() && !l.opened()).toList();
    }

    @Transactional
    public Letter write(UUID userId, String body, LocalDate openOn) {
        LocalDate today = today(userId);
        String text = body == null ? "" : body.strip();
        if (text.length() < 10) {
            throw ApiException.outOfRange("body", "Write at least a sentence.");
        }
        if (text.length() > 5000) {
            throw ApiException.outOfRange("body", "Keep it under 5,000 characters.");
        }
        if (openOn == null || openOn.isBefore(today.plusWeeks(1)) || openOn.isAfter(today.plusYears(5))) {
            throw ApiException.outOfRange("openOn", "Pick a day between a week and 5 years from now.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO future_letter (id, user_id, body, written_on, open_on, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                id, userId, text, Date.valueOf(today), Date.valueOf(openOn), Timestamp.from(Instant.now()));
        return view(require(userId, id), today);
    }

    /** Reads a letter whose day has come, and marks it read. */
    @Transactional
    public Letter open(UUID userId, UUID id) {
        LocalDate today = today(userId);
        Row row = require(userId, id);
        if (row.openOn().isAfter(today)) {
            throw new ApiException(ErrorCode.ENTRY_LOCKED, HttpStatus.FORBIDDEN, "This letter opens on " + row.openOn() + ".");
        }
        jdbc.update("UPDATE future_letter SET opened_at = ? WHERE id = ? AND opened_at IS NULL", Timestamp.from(Instant.now()), id);
        return view(require(userId, id), today);
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        require(userId, id);
        jdbc.update("DELETE FROM future_letter WHERE id = ?", id);
    }

    /**
     * Claims the letters that open today or earlier and have not been announced yet, so
     * the push goes out once. Returns how many were claimed.
     */
    @Transactional
    public int claimDue(UUID userId, LocalDate today) {
        return jdbc.update("UPDATE future_letter SET notified_on = ? WHERE user_id = ? AND open_on <= ? AND notified_on IS NULL",
                Date.valueOf(today), userId, Date.valueOf(today));
    }

    private Letter view(Row r, LocalDate today) {
        boolean ready = !r.openOn().isAfter(today);
        boolean opened = r.openedAt() != null;
        return new Letter(r.id(), r.writtenOn(), r.openOn(), ready, opened, opened ? r.body() : null);
    }

    private List<Row> rows(UUID userId) {
        return jdbc.query("SELECT id, body, written_on, open_on, opened_at FROM future_letter WHERE user_id = ? ORDER BY open_on, created_at",
                (rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getDate(3).toLocalDate(),
                        rs.getDate(4).toLocalDate(),
                        rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant()),
                userId);
    }

    private Row require(UUID userId, UUID id) {
        return rows(userId).stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseThrow(() -> ApiException.notFound("That letter"));
    }

    private LocalDate today(UUID userId) {
        return dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
    }
}
