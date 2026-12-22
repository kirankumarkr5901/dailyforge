package com.dailyforge.insight.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.insight.api.InsightDtos.MilestoneRecapResponse;
import com.dailyforge.insight.domain.MilestoneService;
import com.dailyforge.insight.domain.MilestoneService.RecapPeriod;
import java.time.LocalDate;
import java.util.UUID;
import com.dailyforge.insight.domain.CollectionService;
import com.dailyforge.insight.domain.GhostService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Automatic monthly/yearly recaps — the auto-generated half of "milestones for every month, yearly" (owner feedback). */
@RestController
@RequestMapping("/api/v1/milestones")
public class MilestoneController {

    private final MilestoneService milestones;
    private final CurrentUser currentUser;
    private final IdentityService identity;
    private final CollectionService collection;
    private final GhostService ghost;

    public MilestoneController(
            MilestoneService milestones,
            CurrentUser currentUser,
            IdentityService identity,
            CollectionService collection,
            GhostService ghost) {
        this.ghost = ghost;
        this.collection = collection;
        this.milestones = milestones;
        this.currentUser = currentUser;
        this.identity = identity;
    }

    /** {@code date} anchors which month/year; omitted resolves to the server's own "today", same contract as every other board. */
    @GetMapping("/recap")
    public MilestoneRecapResponse recap(
            @RequestParam RecapPeriod period,
            @RequestParam(required = false) LocalDate date,
            /** Only the period's first this-many days, to compare like with like. */
            @RequestParam(required = false) Integer days) {
        UUID userId = currentUser.require();
        LocalDate resolved = date != null ? date : identity.today(userId);
        return MilestoneRecapResponse.of(milestones.recap(userId, period, resolved, days));
    }

    /** The ghost of last month: this month so far against last month to the same day. */
    @GetMapping("/ghost")
    public GhostService.Ghost ghost() {
        return ghost.ghost(currentUser.require());
    }

    /** The card collection (points idea 21): four sets, each earning a title when full. */
    @GetMapping("/collection")
    public List<CollectionService.CardSet> collection() {
        return collection.sets(currentUser.require());
    }
}
