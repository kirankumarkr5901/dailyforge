package com.dailyforge.nutrition.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.nutrition.domain.TreatMealService;
import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Treat meals: earned by hitting protein and calories, used for points and extra calories. */
@RestController
@RequestMapping("/api/v1/treat-meal")
public class TreatMealController {

    public record UseResponse(TreatMealService.Status status, PointsEnvelope points) {}

    private final TreatMealService treats;
    private final CurrentUser currentUser;

    public TreatMealController(TreatMealService treats, CurrentUser currentUser) {
        this.treats = treats;
        this.currentUser = currentUser;
    }

    @GetMapping
    public TreatMealService.Status status() {
        return treats.status(currentUser.require());
    }

    @PostMapping("/use")
    public UseResponse use() {
        var userId = currentUser.require();
        var paid = treats.use(userId);
        return new UseResponse(treats.status(userId), PointsEnvelope.of(paid));
    }

    @PostMapping("/undo")
    public UseResponse undo() {
        var userId = currentUser.require();
        var refunded = treats.undo(userId);
        return new UseResponse(treats.status(userId), PointsEnvelope.of(refunded));
    }

    @PostMapping("/postpone")
    public TreatMealService.Status postpone() {
        return treats.postpone(currentUser.require());
    }
}
