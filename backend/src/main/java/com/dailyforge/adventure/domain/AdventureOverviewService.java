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
            ExpeditionService.Status expedition,
            CampaignService.Status campaign,
            EventService.Status events) {}

    public record Settled(Overview overview, PointsResult paid) {}

    public record HomeCard(DareService.Dare dare, PlannerService.Adventure next) {}

    private final PlannerService planner;
    private final BucketService bucket;
    private final DareService dares;
    private final ExpeditionService expeditions;
    private final CampaignService campaign;
    private final EventService events;
    private final AdventureSupport support;

    public AdventureOverviewService(PlannerService planner, BucketService bucket, DareService dares,
                                    ExpeditionService expeditions, CampaignService campaign, EventService events,
                                    AdventureSupport support) {
        this.planner = planner;
        this.bucket = bucket;
        this.dares = dares;
        this.expeditions = expeditions;
        this.campaign = campaign;
        this.events = events;
        this.support = support;
    }

    @Transactional
    public Settled overview(UUID userId) {
        LocalDate today = support.today(userId);
        PointsResult paid = AdventureSupport.combine(userId, List.of(
                expeditions.settle(userId, today),
                campaign.settle(userId, today),
                events.settle(userId, today)), support);
        Overview o = new Overview(today, planner.list(userId), bucket.list(userId), dares.current(userId), dares.own(userId),
                expeditions.status(userId), campaign.status(userId), events.status(userId));
        return new Settled(o, paid);
    }

    @Transactional
    public HomeCard home(UUID userId) {
        return new HomeCard(dares.current(userId), planner.next(userId));
    }
}
