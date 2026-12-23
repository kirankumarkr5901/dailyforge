package com.dailyforge.adventure.domain;

import com.dailyforge.points.domain.PointsResult;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Everything on the Adventure page in one read, after paying whatever was reached since the last look. */
@Service
public class AdventureOverviewService {

    public record Overview(
            LocalDate today,
            List<PlannerService.Adventure> adventures,
            List<BucketService.Item> bucket,
            DareService.Dare dare,
            List<DareService.Own> ownDares,
            CampaignService.Status campaign,
            BountyService.Week bounties,
            ComebackService.Quest comeback,
            EventService.Status events) {}

    public record Settled(Overview overview, PointsResult paid) {}

    public record HomeCard(DareService.Dare dare, PlannerService.Adventure next, ComebackService.Quest comeback,
                           GauntletService.HomeLine gauntlet) {}

    private final PlannerService planner;
    private final BucketService bucket;
    private final DareService dares;
    private final CampaignService campaign;
    private final EventService events;
    private final BountyService bounties;
    private final ComebackService comeback;
    private final GauntletService gauntlet;
    private final AdventureSupport support;

    public AdventureOverviewService(PlannerService planner, BucketService bucket, DareService dares,
                                    CampaignService campaign, EventService events, BountyService bounties, ComebackService comeback,
                                    GauntletService gauntlet, AdventureSupport support) {
        this.gauntlet = gauntlet;
        this.planner = planner;
        this.bucket = bucket;
        this.dares = dares;
        this.campaign = campaign;
        this.events = events;
        this.bounties = bounties;
        this.comeback = comeback;
        this.support = support;
    }

    @Transactional
    public Settled overview(UUID userId) {
        LocalDate today = support.today(userId);
        PointsResult paid = AdventureSupport.combine(userId, List.of(
                campaign.settle(userId, today),
                events.settle(userId, today),
                bounties.settle(userId, today),
                comeback.settle(userId, today)), support);
        Overview o = new Overview(today, planner.list(userId), bucket.list(userId), dares.current(userId), dares.own(userId),
                campaign.status(userId), bounties.week(userId, today), comeback.current(userId, today), events.status(userId));
        return new Settled(o, paid);
    }

    @Transactional
    public HomeCard home(UUID userId) {
        LocalDate today = support.today(userId);
        comeback.settle(userId, today);
        return new HomeCard(dares.current(userId), planner.next(userId), comeback.current(userId, today),
                gauntlet.home(userId));
    }
}
