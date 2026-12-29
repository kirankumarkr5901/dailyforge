package com.dailyforge.push.domain;

import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * "Rest is over" as a real push, so it reaches the phone with the app in the background
 * or closed: a phone pauses a backgrounded page, and a timer inside it with it.
 *
 * <p>Held in memory, one per user: starting a new rest replaces the old one, and ending
 * the rest early cancels it. A restart of the server loses a pending rest, which is
 * acceptable for something a few minutes long; the in-app timer still runs.
 *
 * <p>It has its own clock thread. The shared scheduler runs the every-minute reminder jobs on
 * its one thread, so a rest that ended while those were busy waited for them. The devices are
 * read when the rest starts, so a sleeping database can't delay or lose the push either.
 */
@Component
public class RestPushScheduler {

    private static final Logger log = LoggerFactory.getLogger(RestPushScheduler.class);
    /** How long the push service keeps trying a phone it can't reach. */
    private static final int TTL_SECONDS = 300;

    private final ScheduledExecutorService clock =
            Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("rest-push").factory());
    private final PushSender sender;
    /** The rest each user is waiting for; a rest that is no longer here doesn't ring. */
    private final Map<UUID, Object> pending = new ConcurrentHashMap<>();

    public RestPushScheduler(PushSender sender) {
        this.sender = sender;
    }

    public void schedule(UUID userId, int seconds) {
        Instant due = Instant.now().plusSeconds(seconds);
        Object rest = new Object();
        pending.put(userId, rest);
        List<PushSender.Subscription> devices = sender.subscriptions(userId);
        long waitMs = Math.max(0, Duration.between(Instant.now(), due).toMillis());
        clock.schedule(() -> {
            // The clock only tells the time; sending happens elsewhere, so one slow phone delays nobody.
            if (pending.remove(userId, rest)) {
                Thread.ofVirtual().name("rest-push-send").start(() -> ring(devices, due));
            }
        }, waitMs, TimeUnit.MILLISECONDS);
    }

    private void ring(List<PushSender.Subscription> devices, Instant due) {
        int delivered = sender.send(
                devices, new PushSender.Message("Rest is over", "Time for your next set.", "dailyforge-rest-timer", "/workout"),
                TTL_SECONDS);
        // One line per rest, so a missed ring can be placed: here, or between Google and the phone.
        log.info("Rest push accepted for {} of {} devices, {} ms after the rest ended",
                delivered, devices.size(), Duration.between(due, Instant.now()).toMillis());
    }

    public void cancel(UUID userId) {
        pending.remove(userId);
    }

    @PreDestroy
    void stop() {
        clock.shutdownNow();
    }

    boolean isPending(UUID userId) {
        return pending.containsKey(userId);
    }
}
