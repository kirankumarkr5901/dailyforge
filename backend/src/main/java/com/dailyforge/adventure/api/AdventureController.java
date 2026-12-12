package com.dailyforge.adventure.api;

import com.dailyforge.adventure.domain.AdventureOverviewService;
import com.dailyforge.adventure.domain.BucketService;
import com.dailyforge.adventure.domain.CampaignService;
import com.dailyforge.adventure.domain.DareService;
import com.dailyforge.adventure.domain.ExpeditionService;
import com.dailyforge.adventure.domain.MysteryFinisherService;
import com.dailyforge.adventure.domain.PlannerService;
import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The Adventure page (fun ideas 11-15, 17, 18): planner, bucket list, dare, expeditions, campaign, events, mystery finisher. */
@RestController
@RequestMapping("/api/v1/adventure")
public class AdventureController {

    public record AdventureRequest(@NotNull String name, @NotNull PlannerService.Kind kind, @NotNull LocalDate onDate) {}

    public record TitleRequest(@NotNull String title) {}

    public record DoneRequest(@NotNull LocalDate doneOn, UUID photoId, String note) {}

    public record TextRequest(@NotNull String text) {}

    public record StartRequest(@NotNull String key) {}

    public record ClimbRequest(@NotNull LocalDate on, @NotNull Integer metres, String note) {}

    public record EnvelopeResponse(PointsEnvelope points) {}

    public record OverviewResponse(AdventureOverviewService.Overview overview, PointsEnvelope points) {}

    private final AdventureOverviewService overview;
    private final PlannerService planner;
    private final BucketService bucket;
    private final DareService dares;
    private final ExpeditionService expeditions;
    private final CampaignService campaign;
    private final MysteryFinisherService mystery;
    private final CurrentUser currentUser;

    public AdventureController(AdventureOverviewService overview, PlannerService planner, BucketService bucket,
                               DareService dares, ExpeditionService expeditions, CampaignService campaign,
                               MysteryFinisherService mystery, CurrentUser currentUser) {
        this.overview = overview;
        this.planner = planner;
        this.bucket = bucket;
        this.dares = dares;
        this.expeditions = expeditions;
        this.campaign = campaign;
        this.mystery = mystery;
        this.currentUser = currentUser;
    }

    /** points is null unless something was reached since the last look. */
    @GetMapping
    public OverviewResponse get() {
        var settled = overview.overview(currentUser.require());
        return new OverviewResponse(settled.overview(), settled.paid().delta() == 0 ? null : PointsEnvelope.of(settled.paid()));
    }

    @GetMapping("/home")
    public AdventureOverviewService.HomeCard home() {
        return overview.home(currentUser.require());
    }

    @PostMapping("/adventures")
    public PlannerService.Adventure addAdventure(@Valid @RequestBody AdventureRequest r) {
        return planner.add(currentUser.require(), r.name(), r.kind(), r.onDate());
    }

    @DeleteMapping("/adventures/{id}")
    public void deleteAdventure(@PathVariable UUID id) {
        planner.delete(currentUser.require(), id);
    }

    @PostMapping("/bucket")
    public BucketService.Item addBucket(@Valid @RequestBody TitleRequest r) {
        return bucket.add(currentUser.require(), r.title());
    }

    @PostMapping("/bucket/{id}/done")
    public EnvelopeResponse bucketDone(@PathVariable UUID id, @Valid @RequestBody DoneRequest r) {
        return envelope(bucket.complete(currentUser.require(), id, r.doneOn(), r.photoId(), r.note()));
    }

    @PostMapping("/bucket/{id}/reopen")
    public EnvelopeResponse bucketReopen(@PathVariable UUID id) {
        return envelope(bucket.reopen(currentUser.require(), id));
    }

    @DeleteMapping("/bucket/{id}")
    public EnvelopeResponse deleteBucket(@PathVariable UUID id) {
        return envelope(bucket.delete(currentUser.require(), id));
    }

    @PostMapping("/dare/accept")
    public DareService.Dare acceptDare() {
        return dares.accept(currentUser.require());
    }

    @PostMapping("/dare/pass")
    public DareService.Dare passDare() {
        return dares.pass(currentUser.require());
    }

    @PostMapping("/dare/done")
    public EnvelopeResponse dareDone() {
        return envelope(dares.done(currentUser.require()));
    }

    @PostMapping("/dares")
    public DareService.Own addDare(@Valid @RequestBody TextRequest r) {
        return dares.addOwn(currentUser.require(), r.text());
    }

    @DeleteMapping("/dares/{id}")
    public void deleteDare(@PathVariable UUID id) {
        dares.deleteOwn(currentUser.require(), id);
    }

    @PostMapping("/expedition")
    public EnvelopeResponse startExpedition(@Valid @RequestBody StartRequest r) {
        return envelope(expeditions.start(currentUser.require(), r.key()));
    }

    @DeleteMapping("/expedition")
    public void abandonExpedition() {
        expeditions.abandon(currentUser.require());
    }

    @PostMapping("/climbs")
    public EnvelopeResponse logClimb(@Valid @RequestBody ClimbRequest r) {
        return envelope(expeditions.logClimb(currentUser.require(), r.on(), r.metres(), r.note()));
    }

    @DeleteMapping("/climbs/{id}")
    public void deleteClimb(@PathVariable UUID id) {
        expeditions.deleteClimb(currentUser.require(), id);
    }

    @PostMapping("/campaign/next-season")
    public CampaignService.Status nextSeason() {
        return campaign.nextSeason(currentUser.require());
    }

    @GetMapping("/mystery")
    public MysteryFinisherService.Card mystery() {
        return mystery.today(currentUser.require());
    }

    @PostMapping("/mystery/open")
    public MysteryFinisherService.Card openMystery() {
        return mystery.open(currentUser.require());
    }

    @PostMapping("/mystery/done")
    public EnvelopeResponse mysteryDone() {
        return envelope(mystery.done(currentUser.require()));
    }

    private static EnvelopeResponse envelope(com.dailyforge.points.domain.PointsResult r) {
        return new EnvelopeResponse(PointsEnvelope.of(r));
    }
}
