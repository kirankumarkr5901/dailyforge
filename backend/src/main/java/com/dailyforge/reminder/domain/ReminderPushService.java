package com.dailyforge.reminder.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.push.domain.PushSender;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sends each reminder's push at its own time on the days it falls due, like the daily
 * nudge: the reminders are held in memory and reloaded hourly and after every change,
 * and the minute tick only touches the database when one is actually due. A push missed
 * while the server slept still goes out within three hours, and is dropped after that.
 * A reminder already done (or skipped) isn't pushed. A weekend reminder still open on
 * Sunday gets a second push then, at the same time.
 */
@Service
public class ReminderPushService {

    private static final Logger log = LoggerFactory.getLogger(ReminderPushService.class);
    private static final Duration GRACE = Duration.ofHours(3);

    private final ReminderService reminders;
    private final PushSender sender;
    private final DayService dayService;
    private final IdentityService identity;
    private final Clock clock;

    private record Entry(ReminderService.Reminder reminder, ZoneId zone) {}

    /** By reminder id. */
    private final Map<UUID, Entry> schedule = new ConcurrentHashMap<>();
    /** Reminders already looked at for a local date, so the tick stays off the database. */
    private final Map<UUID, LocalDate> handled = new ConcurrentHashMap<>();

    public ReminderPushService(
            ReminderService reminders, PushSender sender, DayService dayService, IdentityService identity, Clock clock) {
        this.reminders = reminders;
        this.sender = sender;
        this.dayService = dayService;
        this.identity = identity;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 8 * * * *")
    public void refreshAll() {
        if (!sender.enabled()) {
            schedule.clear();
            return;
        }
        Map<UUID, Entry> fresh = new ConcurrentHashMap<>();
        Map<UUID, ZoneId> zones = new ConcurrentHashMap<>();
        for (ReminderService.Reminder r : reminders.pushable()) {
            ZoneId zone = zones.computeIfAbsent(r.userId(), this::zoneOf);
            fresh.put(r.id(), new Entry(r, zone));
        }
        schedule.keySet().retainAll(fresh.keySet());
        schedule.putAll(fresh);
    }

    /** After a reminder changes, or the user subscribes or unsubscribes. */
    public void refresh(UUID userId) {
        schedule.values().removeIf(e -> e.reminder().userId().equals(userId));
        if (!sender.enabled()) {
            return;
        }
        List<ReminderService.Reminder> mine = reminders.pushable(userId);
        if (mine.isEmpty()) {
            return;
        }
        ZoneId zone = zoneOf(userId);
        mine.forEach(r -> {
            schedule.put(r.id(), new Entry(r, zone));
            handled.remove(r.id()); // a new time today should still fire
        });
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onChanged(ReminderService.Changed changed) {
        refresh(changed.userId());
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 90_000)
    public void tick() {
        for (Entry e : schedule.values()) {
            ReminderService.Reminder r = e.reminder();
            ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(e.zone());
            LocalDate today = now.toLocalDate();
            if (today.equals(handled.get(r.id()))) {
                continue;
            }
            LocalDate dueOn = r.rule().pushDueOn(today);
            if (dueOn == null) {
                handled.put(r.id(), today);
                continue;
            }
            ZonedDateTime due = today.atTime(r.remindAt()).atZone(e.zone());
            if (now.isBefore(due)) {
                continue;
            }
            handled.put(r.id(), today);
            if (now.isAfter(due.plus(GRACE))) {
                continue;
            }
            try {
                send(r, today, dueOn);
            } catch (Exception ex) {
                log.warn("Reminder push {} failed: {}", r.id(), ex.toString());
            }
        }
    }

    /**
     * Sends once per reminder per day, unless it's switched off, or the occurrence due on
     * {@code dueOn} is already done or skipped. On a weekend reminder's Sunday, {@code dueOn}
     * is the Saturday before, and the push says it's the last day.
     */
    boolean send(ReminderService.Reminder r, LocalDate today, LocalDate dueOn) {
        if (!identity.requireSettings(r.userId()).isFeatureEnabled("REMINDERS")
                || reminders.handled(r.id(), dueOn)
                || !reminders.claimPush(r.id(), today)) {
            return false;
        }
        String body = r.notes() == null ? r.rule().describe() : r.notes();
        if (!dueOn.equals(today)) {
            body = "Last day this weekend. " + body;
        }
        return sender.send(
                        r.userId(),
                        new PushSender.Message(r.title(), body, "dailyforge-reminder-" + r.id(), "/reminders"),
                        3 * 3600)
                > 0;
    }

    private ZoneId zoneOf(UUID userId) {
        return dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
    }
}
