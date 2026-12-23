package com.dailyforge.spend.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.common.security.StructuralChange;
import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import com.dailyforge.spend.domain.PointCostsService;
import com.dailyforge.spend.domain.StakeService;
import com.dailyforge.spend.domain.StreakFreezeService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Ways to spend points beyond rewards (owner decisions 2026-12-12): freezes, stakes, editable costs. */
@RestController
@RequestMapping("/api/v1")
public class SpendController {

    public record FreezeRequest(@NotNull StreakFreezeService.Kind kind, UUID targetId, @NotNull LocalDate date) {}

    public record StakeRequest(@NotNull StakeService.Metric metric, @NotNull BigDecimal target, @NotNull Integer amount) {}

    public record CostRequest(@NotNull String field, @NotNull Integer value) {}

    public record EnvelopeResponse(PointsEnvelope points) {}

    private final StreakFreezeService freezes;
    private final StakeService stakes;
    private final PointCostsService costs;
    private final CurrentUser currentUser;

    public SpendController(
            StreakFreezeService freezes,
            StakeService stakes,
            PointCostsService costs,
            CurrentUser currentUser) {
        this.freezes = freezes;
        this.stakes = stakes;
        this.costs = costs;
        this.currentUser = currentUser;
    }

    @GetMapping("/streak-freezes")
    public StreakFreezeService.Status freezeStatus() {
        return freezes.status(currentUser.require());
    }

    @PostMapping("/streak-freezes")
    public EnvelopeResponse freeze(@Valid @RequestBody FreezeRequest request) {
        return new EnvelopeResponse(PointsEnvelope.of(
                freezes.freeze(currentUser.require(), request.kind(), request.targetId(), request.date())));
    }

    @GetMapping("/stakes")
    public StakeService.Status stakeStatus() {
        return stakes.status(currentUser.require());
    }

    @PostMapping("/stakes")
    public EnvelopeResponse placeStake(@Valid @RequestBody StakeRequest request) {
        return new EnvelopeResponse(PointsEnvelope.of(
                stakes.place(currentUser.require(), request.metric(), request.target(), request.amount())));
    }

    @GetMapping("/point-costs")
    public List<PointCostsService.Cost> pointCosts() {
        return costs.list(currentUser.require());
    }

    @PutMapping("/point-costs/{ruleCode}")
    @StructuralChange
    public List<PointCostsService.Cost> setPointCost(@PathVariable String ruleCode, @Valid @RequestBody CostRequest request) {
        return costs.set(currentUser.require(), ruleCode, request.field(), request.value());
    }
}
