package com.dailyforge.adventure.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.journal.domain.JournalService;
import com.dailyforge.photo.domain.PhotoService;
import com.dailyforge.points.domain.PointsResult;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bucket list (fun idea 12): life adventures, ticked off with a date, an optional progress
 * photo and a note. The note is added to that day's journal entry too, so the story of
 * the day lives where the rest of the journal does.
 */
@Service
public class BucketService {

    static final String SOURCE = "BUCKET";
    static final int MAX_ITEMS = 100;

    public record Item(UUID id, String title, LocalDate doneOn, UUID photoId, String photoUrl, String note) {}

    private final JdbcTemplate jdbc;
    private final AdventureSupport support;
    private final JournalService journal;
    private final PhotoService photos;

    public BucketService(JdbcTemplate jdbc, AdventureSupport support, JournalService journal, PhotoService photos) {
        this.jdbc = jdbc;
        this.support = support;
        this.journal = journal;
        this.photos = photos;
    }

    /** Still to do first (oldest added first), then done (most recent first). */
    @Transactional(readOnly = true)
    public List<Item> list(UUID userId) {
        Map<UUID, String> urls = photos.list(userId).stream()
                .collect(Collectors.toMap(PhotoService.Photo::id, PhotoService.Photo::url, (a, b) -> a));
        return jdbc.query(
                "SELECT id, title, done_on, photo_id, note FROM bucket_item WHERE user_id = ? "
                        + "ORDER BY CASE WHEN done_on IS NULL THEN 0 ELSE 1 END, done_on DESC, created_at",
                (rs, i) -> {
                    UUID photo = rs.getObject(4, UUID.class);
                    Date done = rs.getDate(3);
                    return new Item(rs.getObject(1, UUID.class), rs.getString(2), done == null ? null : done.toLocalDate(),
                            photo, photo == null ? null : urls.get(photo), rs.getString(5));
                },
                userId);
    }

    @Transactional
    public Item add(UUID userId, String title) {
        String clean = title == null ? "" : title.trim();
        if (clean.isEmpty() || clean.length() > 120) {
            throw ApiException.outOfRange("title", "Write what it is, up to 120 characters.");
        }
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM bucket_item WHERE user_id = ?", Integer.class, userId);
        if (n != null && n >= MAX_ITEMS) {
            throw ApiException.outOfRange("title", "Your list holds " + MAX_ITEMS + " items at most.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO bucket_item (id, user_id, title, created_at) VALUES (?, ?, ?, ?)",
                id, userId, clean, Timestamp.from(Instant.now()));
        return new Item(id, clean, null, null, null, null);
    }

    /** Ticks it off: pays once, and adds the note to that day's journal. */
    @Transactional
    public PointsResult complete(UUID userId, UUID id, LocalDate doneOn, UUID photoId, String note) {
        String title = title(userId, id);
        LocalDate today = support.today(userId);
        if (doneOn == null || doneOn.isAfter(today) || doneOn.isBefore(today.minusYears(5))) {
            throw ApiException.outOfRange("doneOn", "Pick the day you did it, up to today.");
        }
        String text = note == null ? "" : note.trim();
        if (text.length() > 1000) {
            throw ApiException.outOfRange("note", "Keep the note under 1,000 characters.");
        }
        if (photoId != null) {
            Integer owned = jdbc.queryForObject("SELECT COUNT(*) FROM progress_photo WHERE id = ? AND user_id = ?",
                    Integer.class, photoId, userId);
            if (owned == null || owned == 0) {
                throw ApiException.notFound("That photo");
            }
        }
        jdbc.update("UPDATE bucket_item SET done_on = ?, photo_id = ?, note = ? WHERE id = ? AND user_id = ?",
                Date.valueOf(doneOn), photoId, text.isEmpty() ? null : text, id, userId);
        List<PointsResult> results = new ArrayList<>();
        if (!text.isEmpty()) {
            results.add(addToJournal(userId, doneOn, title, text));
        }
        results.add(support.payOnce(userId, doneOn, "BUCKET_DONE", SOURCE, id, "Bucket list: " + title, "bucket-done:" + id));
        return AdventureSupport.combine(userId, results, support);
    }

    /** Back on the list; its points are taken back. The journal text stays, it's the user's now. */
    @Transactional
    public PointsResult reopen(UUID userId, UUID id) {
        title(userId, id);
        jdbc.update("UPDATE bucket_item SET done_on = NULL, photo_id = NULL, note = NULL WHERE id = ? AND user_id = ?", id, userId);
        support.reverse(SOURCE, id, "Bucket list item reopened");
        return support.none(userId);
    }

    @Transactional
    public PointsResult delete(UUID userId, UUID id) {
        title(userId, id);
        support.reverse(SOURCE, id, "Bucket list item removed");
        jdbc.update("DELETE FROM bucket_item WHERE id = ? AND user_id = ?", id, userId);
        return support.none(userId);
    }

    private PointsResult addToJournal(UUID userId, LocalDate on, String title, String text) {
        var existing = journal.get(userId, on);
        String line = "Bucket list: " + title + ". " + text;
        String note = existing.map(e -> e.note().isBlank() ? line : e.note() + "\n\n" + line).orElse(line);
        if (note.length() > JournalService.MAX_NOTE) {
            note = note.substring(0, JournalService.MAX_NOTE);
        }
        return journal.save(userId, on, note,
                existing.map(JournalService.Entry::win).orElse(""),
                existing.map(JournalService.Entry::grateful).orElse("")).points();
    }

    private String title(UUID userId, UUID id) {
        List<String> t = jdbc.query("SELECT title FROM bucket_item WHERE id = ? AND user_id = ?", (rs, i) -> rs.getString(1), id, userId);
        if (t.isEmpty()) {
            throw ApiException.notFound("That bucket list item");
        }
        return t.get(0);
    }
}
