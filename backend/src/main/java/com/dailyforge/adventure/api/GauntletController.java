package com.dailyforge.adventure.api;

import com.dailyforge.adventure.domain.GauntletService;
import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import com.dailyforge.points.domain.PointsResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The Gauntlet: the sealed card, its score, and the habit on trial. */
@RestController
@RequestMapping("/api/v1/adventure/gauntlet")
public class GauntletController {

    public record FinishRequest(Integer score) {}

    public record DecideRequest(@NotNull Boolean keep) {}

    public record TextRequest(@NotNull String text) {}

    /** The state after an action, with what it paid. */
    public record Result(GauntletService.Status status, PointsEnvelope points) {}

    private final GauntletService gauntlet;
    private final CurrentUser currentUser;

    public GauntletController(GauntletService gauntlet, CurrentUser currentUser) {
        this.gauntlet = gauntlet;
        this.currentUser = currentUser;
    }

    @GetMapping
    public GauntletService.Status status() {
        return gauntlet.status(currentUser.require());
    }

    @PostMapping("/open")
    public GauntletService.Status open() {
        return gauntlet.open(currentUser.require());
    }

    @PostMapping("/swap")
    public GauntletService.Status swap() {
        return gauntlet.swap(currentUser.require());
    }

    @PostMapping("/dodge")
    public GauntletService.Status dodge() {
        return gauntlet.dodge(currentUser.require());
    }

    @PostMapping("/finish")
    public Result finish(@RequestBody FinishRequest r) {
        return result(currentUser.require(), gauntlet.finish(currentUser.require(), r.score()));
    }

    @PostMapping("/habit/accept")
    public GauntletService.Status accept() {
        return gauntlet.accept(currentUser.require());
    }

    @PostMapping("/habit/decision")
    public Result decide(@Valid @RequestBody DecideRequest r) {
        return result(currentUser.require(), gauntlet.decide(currentUser.require(), r.keep()));
    }

    @PostMapping("/own")
    public GauntletService.Own addOwn(@Valid @RequestBody TextRequest r) {
        return gauntlet.addOwn(currentUser.require(), r.text());
    }

    @DeleteMapping("/own/{id}")
    public void deleteOwn(@PathVariable UUID id) {
        gauntlet.deleteOwn(currentUser.require(), id);
    }

    private Result result(UUID userId, PointsResult paid) {
        return new Result(gauntlet.status(userId), PointsEnvelope.of(paid));
    }
}
