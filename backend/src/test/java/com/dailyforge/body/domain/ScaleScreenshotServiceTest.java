package com.dailyforge.body.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Turning Gemini's read of a scale screenshot into a reading. No network. */
class ScaleScreenshotServiceTest {

    @Test
    void zerosAndImpossibleFiguresAreLeftEmpty() {
        var json = JsonMapper.builder().build();
        var r = ScaleScreenshotService.reading(json.readTree("""
                {"weightKg":74.55,"bodyFatPct":21.9,"muscleMassKg":39.21,"muscleRatePct":52.6,"bodyWaterPct":57,
                 "boneMassKg":2.9,"bmrKcal":1596.4,"proteinPct":16.7,"visceralFat":8,"subcutaneousFatPct":19.6,
                 "bodyAge":0}
                """));
        assertThat(r.weightKg()).isEqualByComparingTo("74.55");
        assertThat(r.bmrKcal()).isEqualTo(1596);
        assertThat(r.visceralFat()).isEqualTo(8);
        assertThat(r.bodyAge()).isNull();

        var odd = ScaleScreenshotService.reading(json.readTree("{\"bodyFatPct\":250}"));
        assertThat(odd.bodyFatPct()).isNull();
        assertThat(odd.weightKg()).isNull();
    }
}
