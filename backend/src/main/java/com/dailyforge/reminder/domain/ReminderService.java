package com.dailyforge.reminder.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reminders (owner request): things to do now and then. Each one is due on the dates its
 * {@link Recurrence} gives and stays due ("overdue since ...") until it's done or skipped.
 * Doing or skipping handles the latest due date, and with it any older missed ones.
 * Done on time (its day, or that weekend) pays {@code REMINDER_DONE} points; undoing it
 * the same day takes them back.
 */
@Service
public class ReminderService {

    static final String SOURCE_TYPE = "REMINDER_DONE";
    static final String RULE_CODE = "REMINDER_DONE";

    private final JdbcTemplate jdbc;
    private final PointsService points;
    private final PointsRuleConfigService ruleConfigs;
    private final DayService dayService;
    private final IdentityService identity;
    private final ApplicationEventPublisher events;

    public ReminderService(
            JdbcTemplate jdbc,
            PointsService points,
            PointsRuleConfigService ruleConfigs,
            DayService dayService,
            IdentityService identity,
            ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.points = points;
        this.ruleConfigs = ruleConfigs;
        this.dayService = dayService;
        this.identity = identity;
        this.events = events;
    }

    /** Published after a change, so the push schedule can reload this user's reminders. */
    public record Changed(UUID userId) {}

    /** {@code points}: paid when it's done on time (0 to 20; 3 unless set). */
    public record Reminder(UUID id, UUID userId, String title, String notes, Recurrence rule, LocalTime remindAt, int points) {}

    public static final int DEFAULT_POINTS = 3;
    public static final int MAX_POINTS = 20;

    /**
     * A reminder as screens show it on {@code today}. {@code dueOn}: the latest due date not
     * yet handled (null when nothing is due); {@code dueSince}: the oldest one, when it has
     * been waiting longer; {@code overdue}: past its on-time window. {@code doneToday}: done
     * (not skipped) today, so Home can show it ticked.
     */
    public record View(
            Reminder reminder,
            String repeats,
            LocalDate dueOn,
            LocalDate dueSince,
            boolean overdue,
            boolean doneToday,
            LocalDate nextOn) {}

    /** The reminders on {@code date}, the user's today (the server decides what today is). */
    public record Board(LocalDate date, List<View> reminders) {}

    public record Write(Board board, PointsResult points) {}

    /** {@code points} null means the default, 3. */
    public record Draft(String title, String notes, Recurrence rule, LocalTime remindAt, Integer points) {}

    public LocalDate today(UUID userId) {
        return dayService.today(zoneOf(userId));
    }

    // ------------------------------------------------------------------ read

    @Transactional(readOnly = true)
    public Board list(UUID userId) {
        LocalDate today = today(userId);
        Map<UUID, LocalDate> lastHandled = new HashMap<>();
        Map<UUID, Boolean> doneToday = new HashMap<>();
        jdbc.query(
                "SELECT reminder_id, MAX(due_on) FROM reminder_done WHERE user_id = ? GROUP BY reminder_id",
                rs -> {
                    lastHandled.put(rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate());
                },
                userId);
        jdbc.query(
                "SELECT reminder_id FROM reminder_done WHERE user_id = ? AND done_on = ? AND skipped = FALSE",
                rs -> {
                    doneToday.put(rs.getObject(1, UUID.class), true);
                },
                userId,
                Date.valueOf(today));
        return new Board(today, reminders(userId).stream()
                .map(r -> view(r, lastHandled.get(r.id()), doneToday.containsKey(r.id()), today))
                .toList());
    }

    static View view(Reminder r, LocalDate lastHandled, boolean doneToday, LocalDate today) {
        List<LocalDate> due = r.rule().dueBetween(lastHandled, today);
        LocalDate dueOn = due.isEmpty() ? null : due.get(due.size() - 1);
        LocalDate dueSince = due.size() > 1 ? due.get(0) : null;
        boolean overdue = dueOn != null && !r.rule().onTime(dueOn, today);
        return new View(r, r.rule().describe(), dueOn, dueSince, overdue, doneToday, r.rule().nextAfter(today));
    }

    public List<Reminder> reminders(UUID userId) {
        return jdbc.query(
                "SELECT * FROM reminder WHERE user_id = ? ORDER BY remind_at, created_at", (rs, i) -> map(rs), userId);
    }

    /** Every reminder of users who can get a push, for the push schedule. */
    public List<Reminder> pushable() {
        return jdbc.query(
                "SELECT r.* FROM reminder r WHERE EXISTS (SELECT 1 FROM push_subscription ps WHERE ps.user_id = r.user_id)",
                (rs, i) -> map(rs));
    }

    public List<Reminder> pushable(UUID userId) {
        return jdbc.query(
                "SELECT r.* FROM reminder r WHERE r.user_id = ? "
                        + "AND EXISTS (SELECT 1 FROM push_subscription ps WHERE ps.user_id = r.user_id)",
                (rs, i) -> map(rs),
                userId);
    }

    private static Reminder map(ResultSet rs) throws SQLException {
        Date onDate = rs.getDate("on_date");
        Recurrence rule = new Recurrence(
                Recurrence.Kind.valueOf(rs.getString("kind")),
                (Integer) rs.getObject("days_mask"),
                (Integer) rs.getObject("every_weeks"),
                (Integer) rs.getObject("month_day"),
                (Integer) rs.getObject("nth"),
                (Integer) rs.getObject("weekday"),
                (Integer) rs.getObject("year_month"),
                onDate == null ? null : onDate.toLocalDate(),
                rs.getDate("start_date").toLocalDate());
        return new Reminder(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getString("title"),
                rs.getString("notes"),
                rule,
                rs.getTime("remind_at").toLocalTime(),
                rs.getInt("points"));
    }

    // ------------------------------------------------------------------ write

    @Transactional
    public Board create(UUID userId, Draft draft) {
        Draft d = clean(draft);
        jdbc.update(
                "INSERT INTO reminder (id, user_id, title, notes, kind, days_mask, every_weeks, month_day, nth, weekday, "
                        + "year_month, on_date, start_date, remind_at, points, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), userId, d.title(), d.notes(), d.rule().kind().name(), d.rule().daysMask(),
                d.rule().everyWeeks(), d.rule().monthDay(), d.rule().nth(), d.rule().weekday(), d.rule().yearMonth(),
                d.rule().onDate() == null ? null : Date.valueOf(d.rule().onDate()), Date.valueOf(d.rule().start()),
                Time.valueOf(d.remindAt()), d.points(), Timestamp.from(Instant.now()));
        events.publishEvent(new Changed(userId));
        return list(userId);
    }

    /**
     * Changes a reminder. A new rule starts fresh from its start date: occurrences already
     * handled stay handled, so an edit never brings back old ones.
     */
    @Transactional
    public Board update(UUID userId, UUID id, Draft draft) {
        require(userId, id);
        Draft d = clean(draft);
        jdbc.update(
                "UPDATE reminder SET title = ?, notes = ?, kind = ?, days_mask = ?, every_weeks = ?, month_day = ?, nth = ?, "
                        + "weekday = ?, year_month = ?, on_date = ?, start_date = ?, remind_at = ?, points = ? "
                        + "WHERE id = ? AND user_id = ?",
                d.title(), d.notes(), d.rule().kind().name(), d.rule().daysMask(), d.rule().everyWeeks(),
                d.rule().monthDay(), d.rule().nth(), d.rule().weekday(), d.rule().yearMonth(),
                d.rule().onDate() == null ? null : Date.valueOf(d.rule().onDate()), Date.valueOf(d.rule().start()),
                Time.valueOf(d.remindAt()), d.points(), id, userId);
        events.publishEvent(new Changed(userId));
        return list(userId);
    }

    /** Removes it; points already paid stay. */
    @Transactional
    public Board delete(UUID userId, UUID id) {
        require(userId, id);
        jdbc.update("DELETE FROM reminder WHERE id = ? AND user_id = ?", id, userId);
        events.publishEvent(new Changed(userId));
        return list(userId);
    }

    /** Done: handles the latest due date (and any older ones). Pays if it's on time. */
    @Transactional
    public Write done(UUID userId, UUID id) {
        return handle(userId, id, false);
    }

    /** Skipped this time: handled, no points. */
    @Transactional
    public Write skip(UUID userId, UUID id) {
        return handle(userId, id, true);
    }

    private Write handle(UUID userId, UUID id, boolean skipped) {
        Reminder r = require(userId, id);
        LocalDate today = today(userId);
        View v = view(r, lastHandled(id), false, today);
        if (v.dueOn() == null) {
            return new Write(list(userId), zeroResult(userId)); // nothing due: a second tap is harmless
        }
        UUID rowId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO reminder_done (id, reminder_id, user_id, due_on, done_on, skipped, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                rowId, id, userId, Date.valueOf(v.dueOn()), Date.valueOf(today), skipped, Timestamp.from(Instant.now()));
        // The reminder's own points; switching the rule off still stops every payout.
        int amount = ruleConfigs.getSystemDefault(RULE_CODE).enabled() ? r.points() : 0;
        PointsResult paid = skipped || amount <= 0 || !r.rule().onTime(v.dueOn(), today)
                ? zeroResult(userId)
                : points.award(new AwardCommand(
                        userId, today, PointsCategory.HABIT, RULE_CODE, amount, SOURCE_TYPE, rowId,
                        "Reminder: " + r.title(), "reminder-done:" + rowId));
        return new Write(list(userId), paid);
    }

    /** Takes back today's "done" (Home's untick), and the points it paid. */
    @Transactional
    public Write undo(UUID userId, UUID id) {
        require(userId, id);
        List<UUID> rows = jdbc.queryForList(
                "SELECT id FROM reminder_done WHERE reminder_id = ? AND done_on = ? AND skipped = FALSE ORDER BY due_on DESC",
                UUID.class, id, Date.valueOf(today(userId)));
        if (rows.isEmpty()) {
            return new Write(list(userId), zeroResult(userId));
        }
        int before = points.snapshot(userId, zoneOf(userId)).total();
        points.reverseBySource(SOURCE_TYPE, rows.get(0), "Reminder unticked");
        jdbc.update("DELETE FROM reminder_done WHERE id = ?", rows.get(0));
        int after = points.snapshot(userId, zoneOf(userId)).total();
        return new Write(list(userId), new PointsResult(List.of(), after - before, after, List.of()));
    }

    /** Whether the occurrence due on {@code due} was already handled (done or skipped). */
    public boolean handled(UUID id, LocalDate due) {
        LocalDate last = lastHandled(id);
        return last != null && !last.isBefore(due);
    }

    /** Claims today's push for a reminder; false if it was already sent (so a restart never sends twice). */
    @Transactional
    public boolean claimPush(UUID id, LocalDate today) {
        return jdbc.update(
                        "UPDATE reminder SET last_pushed_on = ? WHERE id = ? AND (last_pushed_on IS NULL OR last_pushed_on < ?)",
                        Date.valueOf(today), id, Date.valueOf(today))
                == 1;
    }

    private LocalDate lastHandled(UUID id) {
        Date last = jdbc.queryForObject("SELECT MAX(due_on) FROM reminder_done WHERE reminder_id = ?", Date.class, id);
        return last == null ? null : last.toLocalDate();
    }

    private Reminder require(UUID userId, UUID id) {
        List<Reminder> found = jdbc.query(
                "SELECT * FROM reminder WHERE id = ? AND user_id = ?", (rs, i) -> map(rs), id, userId);
        if (found.isEmpty()) throw ApiException.notFound("That reminder");
        return found.get(0);
    }

    private static Draft clean(Draft d) {
        if (d == null || d.rule() == null) throw ApiException.outOfRange("kind", "Pick how often it repeats.");
        String title = d.title() == null ? "" : d.title().strip();
        if (title.isEmpty()) throw ApiException.outOfRange("title", "Say what to remind you about.");
        if (title.length() > 80) title = title.substring(0, 80).strip();
        String notes = d.notes() == null || d.notes().isBlank() ? null : d.notes().strip();
        if (notes != null && notes.length() > 300) notes = notes.substring(0, 300).strip();
        if (d.remindAt() == null) throw ApiException.outOfRange("remindAt", "Pick a time.");
        Recurrence rule = d.rule().validated();
        // Keep only the fields this kind uses, so a stale field never changes what it means.
        Recurrence kept = switch (rule.kind()) {
            case DAYS -> new Recurrence(rule.kind(), rule.daysMask(), rule.everyWeeks(), null, null, null, null, null, rule.start());
            case MONTH_DATE -> new Recurrence(rule.kind(), null, null, rule.monthDay(), null, null, null, null, rule.start());
            case MONTH_NTH -> new Recurrence(rule.kind(), null, null, null, rule.nth(), rule.weekday(), null, null, rule.start());
            case YEARLY -> new Recurrence(rule.kind(), null, null, rule.monthDay(), null, null, rule.yearMonth(), null, rule.start());
            case ONCE -> new Recurrence(rule.kind(), null, null, null, null, null, null, rule.onDate(),
                    rule.start().isAfter(rule.onDate()) ? rule.onDate() : rule.start());
        };
        int points = d.points() == null ? DEFAULT_POINTS : d.points();
        if (points < 0 || points > MAX_POINTS) {
            throw ApiException.outOfRange("points", "Points go from 0 to " + MAX_POINTS + ".");
        }
        return new Draft(title, notes, kept, d.remindAt().withSecond(0).withNano(0), points);
    }

    private PointsResult zeroResult(UUID userId) {
        return new PointsResult(List.of(), 0, points.snapshot(userId, zoneOf(userId)).total(), List.of());
    }

    public ZoneId zoneOf(UUID userId) {
        return dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
    }
}
