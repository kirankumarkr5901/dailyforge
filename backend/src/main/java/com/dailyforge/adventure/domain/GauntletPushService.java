package com.dailyforge.adventure.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.push.domain.PushSender;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * "The Gauntlet is open", at 8 am on a surprise day. Which days those are is worked out, not
 * looked up, so the minute tick only touches the database when there is a push to send.
 */
@Service
public class GauntletPushService {

    private static final Logger log = LoggerFactory.getLogger(GauntletPushService.class);
    static final LocalTime AT = LocalTime.of(8, 0);
    /** A server that slept through 8 am still sends it until this time. */
    static final LocalTime LATEST = LocalTime.of(12, 0);

    private final JdbcTemplate jdbc;
    private final PushSender sender;
    private final GauntletService gauntlet;
    private final DayService dayService;
    private final Clock clock;

    /** Everyone with notifications on, and their time zone. */
    private final Map<UUID, ZoneId> zones = new ConcurrentHashMap<>();
    private final Map<UUID, LocalDate> handled = new ConcurrentHashMap<>();

    public GauntletPushService(JdbcTemplate jdbc, PushSender sender, GauntletService gauntlet, DayService dayService, Clock clock) {
        this.jdbc = jdbc;
        this.sender = sender;
        this.gauntlet = gauntlet;
        this.dayService = dayService;
        this.clock = clock;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 7 * * * *")
    public void refreshAll() {
        Map<UUID, ZoneId> fresh = new ConcurrentHashMap<>();
        if (sender.enabled()) {
            jdbc.query("SELECT us.user_id, us.time_zone FROM user_settings us "
                            + "WHERE EXISTS (SELECT 1 FROM push_subscription ps WHERE ps.user_id = us.user_id)",
                    rs -> {
                        fresh.put(rs.getObject(1, UUID.class), dayService.zoneOf(rs.getString(2)));
                    });
        }
        zones.keySet().retainAll(fresh.keySet());
        zones.putAll(fresh);
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 75_000)
    public void tick() {
        zones.forEach((userId, zone) -> {
            ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
            LocalDate today = now.toLocalDate();
            LocalTime time = now.toLocalTime();
            if (time.isBefore(AT) || time.isAfter(LATEST) || today.equals(handled.put(userId, today))) {
                return;
            }
            try {
                send(userId, today);
            } catch (RuntimeException e) {
                log.warn("Gauntlet push for {} failed: {}", userId, e.toString());
            }
        });
    }

    public boolean send(UUID userId, LocalDate today) {
        if (!GauntletService.opensOn(userId, today) || !gauntlet.claimPush(userId, today)) {
            return false;
        }
        return sender.send(userId, new PushSender.Message("The Gauntlet is open",
                "A sealed challenge is waiting. It's gone at midnight.", "dailyforge-gauntlet", "/adventure"), 12 * 3600) > 0;
    }
}
