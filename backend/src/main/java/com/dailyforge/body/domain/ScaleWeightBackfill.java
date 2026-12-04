package com.dailyforge.body.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * On start-up, gives every smart-scale reading saved before weights were kept in step a
 * weight log for its day, so the Body page's weight matches the scale. Does nothing once
 * they all have one.
 */
@Component
public class ScaleWeightBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ScaleWeightBackfill.class);

    private final ScaleReadingService scale;

    public ScaleWeightBackfill(ScaleReadingService scale) {
        this.scale = scale;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int n = scale.backfillWeights();
            if (n > 0) {
                log.info("Carried {} smart-scale weights over to the weight log", n);
            }
        } catch (RuntimeException e) {
            // Never stop the app from starting over this.
            log.warn("Smart-scale weight backfill skipped: {}", e.getMessage());
        }
    }
}
