package com.dailyforge.forge.domain;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Forge 66's AI work, off the page load (owner report: Forge 66 wasn't loading). Naming
 * the week's boss and planning an AI program's next week used to run inside the request
 * that opens the screen, so a slow or blocked AI held the page for a minute or more. Now
 * the page gets the plain boss name and last week's quests at once, and the AI's version
 * lands in the background, after the request's own changes are saved.
 */
@Component
public class ForgeBackground {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ForgeBackground.class);

    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "forge-ai");
        t.setDaemon(true);
        return t;
    });
    /** One job per key at a time ("plan:<user>", "boss:<id>"). */
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final TransactionTemplate tx;

    public ForgeBackground(PlatformTransactionManager transactions) {
        this.tx = new TransactionTemplate(transactions);
    }

    /** Runs {@code job} in its own transaction once the current one commits; skipped if {@code key} is already running. */
    public void submit(String key, Runnable job) {
        if (!running.add(key)) {
            return;
        }
        Runnable task = () -> {
            try {
                tx.executeWithoutResult(s -> job.run());
            } catch (RuntimeException e) {
                log.warn("Forge background job {} failed: {}", key, e.toString());
            } finally {
                running.remove(key);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_COMMITTED) {
                        executor.submit(task);
                    } else {
                        running.remove(key);
                    }
                }
            });
        } else {
            executor.submit(task);
        }
    }
}
