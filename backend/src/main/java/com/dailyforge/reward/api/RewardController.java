package com.dailyforge.reward.api;

import com.dailyforge.common.security.StructuralChange;
import com.dailyforge.common.error.StaleWrite;
import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.reward.api.RewardDtos.CreateRewardRequest;
import com.dailyforge.reward.api.RewardDtos.MysteryInfoResponse;
import com.dailyforge.reward.api.RewardDtos.MysteryResponse;
import com.dailyforge.reward.api.RewardDtos.SavingsRequest;
import com.dailyforge.reward.api.RewardDtos.SavingsResponse;
import com.dailyforge.reward.api.RewardDtos.RedeemResponse;
import com.dailyforge.reward.api.RewardDtos.RedemptionResponse;
import com.dailyforge.reward.api.RewardDtos.RefundResponse;
import com.dailyforge.reward.api.RewardDtos.RewardResponse;
import com.dailyforge.reward.domain.RewardService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Rewards and redemption (spec §8.9) — the sink the points economy needs to be a real loop. */
@RestController
@RequestMapping("/api/v1")
public class RewardController {

    private final RewardService rewardService;
    private final CurrentUser currentUser;

    public RewardController(RewardService rewardService, CurrentUser currentUser) {
        this.rewardService = rewardService;
        this.currentUser = currentUser;
    }

    @GetMapping("/rewards")
    public List<RewardResponse> list() {
        return rewardService.listWithAllowance(currentUser.require()).stream().map(RewardResponse::of).toList();
    }

    @PostMapping("/rewards")
    @ResponseStatus(HttpStatus.CREATED)
    @StructuralChange
    public RewardResponse create(@Valid @RequestBody CreateRewardRequest request) {
        var reward =
                rewardService.create(
                        currentUser.require(),
                        request.name().trim(),
                        request.cost(),
                        request.icon(),
                        request.tier(),
                        !Boolean.FALSE.equals(request.isRepeatable()),
                        request.stock(),
                        request.condition());
        return RewardResponse.of(reward);
    }

    /** Same body as create — a reward is small enough that a full replace beats a patch language. */
    @PutMapping("/rewards/{id}")
    @StructuralChange
    public RewardResponse update(
            @PathVariable UUID id,
            @RequestHeader(value = "If-Match", required = false) Long ifMatch,
            @Valid @RequestBody CreateRewardRequest request) {
        StaleWrite.check(ifMatch, rewardService.requireOwned(id, currentUser.require()).getVersion(), "That reward");
        var reward =
                rewardService.update(
                        id,
                        currentUser.require(),
                        request.name().trim(),
                        request.cost(),
                        request.icon(),
                        request.tier(),
                        !Boolean.FALSE.equals(request.isRepeatable()),
                        request.stock(),
                        request.condition());
        return RewardResponse.of(reward);
    }

    @DeleteMapping("/rewards/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @StructuralChange
    public void archive(@PathVariable UUID id) {
        rewardService.archive(id, currentUser.require());
    }

    @PostMapping("/rewards/{id}/redeem")
    public RedeemResponse redeem(@PathVariable UUID id) {
        var result = rewardService.redeem(id, currentUser.require());
        return RedeemResponse.of(result.redemption(), result.points());
    }

    /** Puts points aside toward a reward (points idea 4). */
    @PostMapping("/rewards/{id}/savings")
    public SavingsResponse save(@PathVariable UUID id, @Valid @RequestBody SavingsRequest request) {
        return SavingsResponse.of(rewardService.depositSavings(id, currentUser.require(), request.amount()));
    }

    /** Takes all of a reward's savings back to the balance. */
    @DeleteMapping("/rewards/{id}/savings")
    public SavingsResponse withdraw(@PathVariable UUID id) {
        return SavingsResponse.of(rewardService.withdrawSavings(id, currentUser.require()));
    }

    @GetMapping("/rewards/mystery")
    public MysteryInfoResponse mysteryInfo() {
        return new MysteryInfoResponse(rewardService.mysteryPrice(currentUser.require()));
    }

    /** The mystery box (points idea 7): a random reward from the list, for a set price. */
    @PostMapping("/rewards/mystery")
    public MysteryResponse mystery() {
        return MysteryResponse.of(rewardService.mystery(currentUser.require()));
    }

    @GetMapping("/reward-redemptions")
    public List<RedemptionResponse> redemptions() {
        return rewardService.listRedemptions(currentUser.require()).stream().map(RedemptionResponse::of).toList();
    }

    @DeleteMapping("/reward-redemptions/{id}")
    public RefundResponse refund(@PathVariable UUID id) {
        return RefundResponse.of(rewardService.refund(id, currentUser.require()));
    }
}
