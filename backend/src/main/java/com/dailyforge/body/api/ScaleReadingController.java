package com.dailyforge.body.api;

import com.dailyforge.body.domain.ScaleReadingService;
import com.dailyforge.body.domain.ScaleScreenshotService;
import com.dailyforge.common.security.CurrentUser;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Smart-scale readings (owner request): one a day, and reading a scale app's screenshot. */
@RestController
@RequestMapping("/api/v1/body-metrics/scale")
public class ScaleReadingController {

    private final ScaleReadingService readings;
    private final ScaleScreenshotService screenshots;
    private final CurrentUser currentUser;
    private final com.dailyforge.body.domain.CalorieSuggestionService calories;
    private final com.dailyforge.body.domain.BodyForecastService forecasts;

    public ScaleReadingController(
            ScaleReadingService readings,
            ScaleScreenshotService screenshots,
            CurrentUser currentUser,
            com.dailyforge.body.domain.CalorieSuggestionService calories,
            com.dailyforge.body.domain.BodyForecastService forecasts) {
        this.calories = calories;
        this.forecasts = forecasts;
        this.readings = readings;
        this.screenshots = screenshots;
        this.currentUser = currentUser;
    }

    public record ReadingsResponse(List<ScaleReadingService.Reading> readings) {}

    public record SaveRequest(
            BigDecimal weightKg,
            BigDecimal bodyFatPct,
            BigDecimal muscleMassKg,
            BigDecimal muscleRatePct,
            BigDecimal bodyWaterPct,
            BigDecimal boneMassKg,
            Integer bmrKcal,
            BigDecimal proteinPct,
            Integer visceralFat,
            BigDecimal subcutaneousFatPct,
            Integer bodyAge) {}

    public record ScreenshotRequest(String photo) {}

    /** Newest first. */
    @GetMapping
    public ReadingsResponse list(@RequestParam(defaultValue = "26") int limit) {
        return new ReadingsResponse(readings.list(currentUser.require(), limit));
    }

    @PutMapping("/{date}")
    public ScaleReadingService.Reading save(@PathVariable LocalDate date, @RequestBody SaveRequest r) {
        UUID userId = currentUser.require();
        return readings.save(userId, new ScaleReadingService.Reading(
                date, r.weightKg(), r.bodyFatPct(), r.muscleMassKg(), r.muscleRatePct(), r.bodyWaterPct(),
                r.boneMassKg(), r.bmrKcal(), r.proteinPct(), r.visceralFat(), r.subcutaneousFatPct(), r.bodyAge()));
    }

    @DeleteMapping("/{date}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable LocalDate date) {
        readings.delete(currentUser.require(), date);
    }

    /** A calorie budget from the latest BMR (owner request); 204 when no reading has one. */
    @GetMapping("/calorie-suggestion")
    public org.springframework.http.ResponseEntity<com.dailyforge.body.domain.CalorieSuggestionService.Suggestion> calorieSuggestion() {
        var s = calories.suggest(currentUser.require());
        return s == null ? org.springframework.http.ResponseEntity.noContent().build() : org.springframework.http.ResponseEntity.ok(s);
    }

    public record ForecastResponse(
            List<com.dailyforge.body.domain.BodyForecastService.Forecast> forecasts,
            com.dailyforge.body.domain.BodyForecastService.Targets ownTargets,
            com.dailyforge.body.domain.BodyForecastService.Plan plan) {}

    /** "Where you're heading" (owner request): trends and when each target is reached. */
    @GetMapping("/forecast")
    public ForecastResponse forecast() {
        UUID userId = currentUser.require();
        var list = forecasts.forecast(userId);
        return new ForecastResponse(list, forecasts.targets(userId), forecasts.plan(userId, list));
    }

    /** The user's own targets; a missing one goes back to the app's suggestion. */
    @PutMapping("/targets")
    public com.dailyforge.body.domain.BodyForecastService.Targets saveTargets(
            @RequestBody com.dailyforge.body.domain.BodyForecastService.Targets targets) {
        return forecasts.saveTargets(currentUser.require(), targets);
    }

    /** The figures on a scale app's screenshot, for checking before saving; nothing is saved. */
    @PostMapping("/read")
    public ScaleReadingService.Reading read(@RequestBody ScreenshotRequest request) {
        return screenshots.read(currentUser.require(), request == null ? null : request.photo());
    }
}
