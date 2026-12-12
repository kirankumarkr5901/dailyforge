package com.dailyforge.play.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.play.domain.CoachService;
import com.dailyforge.play.domain.FitnessAgeService;
import com.dailyforge.play.domain.PredictionService;
import com.dailyforge.play.domain.RouletteService;
import com.dailyforge.play.domain.TrophyService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The third batch of fun ideas: fitness age, predict your week, roulette, trophies, coach. */
@RestController
@RequestMapping("/api/v1/play")
public class PlayController {

    public record PredictRequest(@NotNull Integer workouts, @NotNull Double km) {}

    public record OptionRequest(@NotNull String label) {}

    private final FitnessAgeService fitnessAge;
    private final PredictionService predictions;
    private final RouletteService roulette;
    private final TrophyService trophies;
    private final CoachService coach;
    private final CurrentUser currentUser;

    public PlayController(FitnessAgeService fitnessAge, PredictionService predictions,
                          RouletteService roulette, TrophyService trophies, CoachService coach, CurrentUser currentUser) {
        this.fitnessAge = fitnessAge;
        this.predictions = predictions;
        this.roulette = roulette;
        this.trophies = trophies;
        this.coach = coach;
        this.currentUser = currentUser;
    }

    @GetMapping("/fitness-age")
    public FitnessAgeService.FitnessAge fitnessAge() {
        return fitnessAge.get(currentUser.require());
    }

    @GetMapping("/prediction")
    public PredictionService.Status prediction() {
        return predictions.status(currentUser.require());
    }

    @PostMapping("/prediction")
    public PredictionService.Status predict(@Valid @RequestBody PredictRequest r) {
        return predictions.predict(currentUser.require(), r.workouts(), r.km());
    }

    @GetMapping("/roulette")
    public RouletteService.Status roulette() {
        return roulette.status(currentUser.require());
    }

    @PostMapping("/roulette/spin")
    public RouletteService.Status spin() {
        return roulette.spin(currentUser.require());
    }

    @PostMapping("/roulette/options")
    public RouletteService.Status addOption(@Valid @RequestBody OptionRequest r) {
        return roulette.addOption(currentUser.require(), r.label());
    }

    @DeleteMapping("/roulette/options/{id}")
    public RouletteService.Status deleteOption(@PathVariable UUID id) {
        return roulette.deleteOption(currentUser.require(), id);
    }

    @GetMapping("/trophies")
    public List<TrophyService.Trophy> trophies() {
        return trophies.shelf(currentUser.require());
    }

    @GetMapping("/coach")
    public CoachService.Today coach() {
        return coach.today(currentUser.require());
    }
}
