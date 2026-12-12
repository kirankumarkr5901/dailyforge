package com.dailyforge.adventure.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.points.domain.PointsResult;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Weekend dare (fun idea 13): each Friday a dare card, from the built-in list plus the
 * user's own. Accept or pass; an accepted dare marked done by Sunday pays. Monday to
 * Thursday shows last weekend's dare and when the next one comes.
 */
@Service
public class DareService {

    static final String SOURCE = "DARE";

    static final List<String> BUILT_IN = List.of(
            "Catch a sunrise from a hilltop.",
            "Run a route you've never run before.",
            "A no-phone morning: nothing until noon.",
            "Try a sport you've never played.",
            "Swim somewhere that isn't a pool.",
            "Walk 15,000 steps in one day.",
            "Cook a high-protein meal you've never made.",
            "Do 100 push-ups before lunch, any way you like.",
            "Take a cold shower and stay in for 2 minutes.",
            "Hike a trail at least 8 km long.",
            "Cycle to somewhere you'd normally drive.",
            "Stretch for 20 minutes before bed both nights.",
            "Visit a park you've never been to and walk all of it.",
            "Climb 50 floors of stairs in a day.",
            "Run your usual loop backwards.",
            "Ask a friend to train with you.",
            "Spend a whole day without sugar.",
            "Play a pick-up game: football, badminton or cricket.",
            "Do a 30-minute yoga class.",
            "Be in bed by 10 both nights.",
            "Walk to a breakfast spot at least 3 km away.",
            "Try rock climbing or bouldering.",
            "Write down three things that went well this week.",
            "A digital sunset: screens off at 9 pm.",
            "Explore your city on foot for two hours with no plan.");

    public enum Status { OFFERED, ACCEPTED, PASSED, DONE }

    public record Dare(LocalDate weekStart, String text, Status status, LocalDate doneOn, boolean open, LocalDate nextOn) {}

    public record Own(UUID id, String text) {}

    private final JdbcTemplate jdbc;
    private final AdventureSupport support;

    public DareService(JdbcTemplate jdbc, AdventureSupport support) {
        this.jdbc = jdbc;
        this.support = support;
    }

    /** The Friday a dare week starts on. */
    static LocalDate weekStart(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.FRIDAY));
    }

    /** Friday to Sunday: the dare can be accepted, passed or done. */
    static boolean open(LocalDate today) {
        DayOfWeek d = today.getDayOfWeek();
        return d == DayOfWeek.FRIDAY || d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY;
    }

    /** This weekend's dare (dealt on first look), or last weekend's from Monday to Thursday. */
    @Transactional
    public Dare current(UUID userId) {
        LocalDate today = support.today(userId);
        LocalDate week = weekStart(today);
        boolean open = open(today);
        LocalDate next = week.plusDays(7);
        List<Dare> row = find(userId, week, open, next);
        if (!row.isEmpty()) {
            return row.get(0);
        }
        if (!open) {
            return new Dare(week, null, null, null, false, next);
        }
        String text = deal(userId, week);
        jdbc.update("INSERT INTO dare_week (user_id, week_start, dare_text, status) VALUES (?, ?, ?, 'OFFERED')",
                userId, Date.valueOf(week), text);
        return new Dare(week, text, Status.OFFERED, null, true, next);
    }

    @Transactional
    public Dare accept(UUID userId) {
        move(userId, Status.OFFERED, Status.ACCEPTED);
        return current(userId);
    }

    @Transactional
    public Dare pass(UUID userId) {
        move(userId, Status.OFFERED, Status.PASSED);
        return current(userId);
    }

    @Transactional
    public PointsResult done(UUID userId) {
        LocalDate today = support.today(userId);
        LocalDate week = move(userId, Status.ACCEPTED, Status.DONE);
        jdbc.update("UPDATE dare_week SET done_on = ? WHERE user_id = ? AND week_start = ?", Date.valueOf(today), userId, Date.valueOf(week));
        String text = jdbc.queryForObject("SELECT dare_text FROM dare_week WHERE user_id = ? AND week_start = ?",
                String.class, userId, Date.valueOf(week));
        return support.payOnce(userId, today, "DARE_DONE", SOURCE, null, "Dare done: " + text, "dare-done:" + week);
    }

    @Transactional(readOnly = true)
    public List<Own> own(UUID userId) {
        return jdbc.query("SELECT id, text FROM user_dare WHERE user_id = ? ORDER BY created_at",
                (rs, i) -> new Own(rs.getObject(1, UUID.class), rs.getString(2)), userId);
    }

    @Transactional
    public Own addOwn(UUID userId, String text) {
        String clean = text == null ? "" : text.trim();
        if (clean.length() < 3 || clean.length() > 160) {
            throw ApiException.outOfRange("text", "Write the dare in 3 to 160 characters.");
        }
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM user_dare WHERE user_id = ?", Integer.class, userId);
        if (n != null && n >= 50) {
            throw ApiException.outOfRange("text", "You can keep 50 of your own dares.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO user_dare (id, user_id, text, created_at) VALUES (?, ?, ?, ?)", id, userId, clean,
                Timestamp.from(Instant.now()));
        return new Own(id, clean);
    }

    @Transactional
    public void deleteOwn(UUID userId, UUID id) {
        if (jdbc.update("DELETE FROM user_dare WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("That dare");
        }
    }

    /** A dare not dealt in the last 8 weeks, picked the same way on every look this week. */
    private String deal(UUID userId, LocalDate week) {
        List<String> pool = new ArrayList<>(BUILT_IN);
        pool.addAll(own(userId).stream().map(Own::text).toList());
        List<String> recent = jdbc.query("SELECT dare_text FROM dare_week WHERE user_id = ? AND week_start >= ?",
                (rs, i) -> rs.getString(1), userId, Date.valueOf(week.minusWeeks(8)));
        List<String> fresh = pool.stream().filter(t -> !recent.contains(t)).toList();
        List<String> from = fresh.isEmpty() ? pool : fresh;
        Random random = new Random(userId.getLeastSignificantBits() ^ week.toEpochDay());
        return from.get(random.nextInt(from.size()));
    }

    private LocalDate move(UUID userId, Status from, Status to) {
        LocalDate today = support.today(userId);
        if (!open(today)) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Dares run Friday to Sunday.");
        }
        current(userId);
        LocalDate week = weekStart(today);
        int changed = jdbc.update("UPDATE dare_week SET status = ? WHERE user_id = ? AND week_start = ? AND status = ?",
                to.name(), userId, Date.valueOf(week), from.name());
        if (changed == 0) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That dare has already moved on.");
        }
        return week;
    }

    private List<Dare> find(UUID userId, LocalDate week, boolean open, LocalDate next) {
        return jdbc.query("SELECT week_start, dare_text, status, done_on FROM dare_week WHERE user_id = ? AND week_start = ?",
                (rs, i) -> {
                    Date done = rs.getDate(4);
                    return new Dare(rs.getDate(1).toLocalDate(), rs.getString(2), Status.valueOf(rs.getString(3)),
                            done == null ? null : done.toLocalDate(), open, next);
                },
                userId, Date.valueOf(week));
    }
}
