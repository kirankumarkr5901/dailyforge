package com.dailyforge.workout.api;

import com.dailyforge.common.error.StaleWrite;
import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.workout.api.WorkoutDtos.DeleteSetResponse;
import com.dailyforge.workout.api.WorkoutDtos.ExerciseBoardEntry;
import com.dailyforge.workout.api.WorkoutDtos.LogSetRequest;
import com.dailyforge.workout.api.WorkoutDtos.PrResponse;
import com.dailyforge.workout.api.WorkoutDtos.SessionResponse;
import com.dailyforge.workout.api.WorkoutDtos.SetResponse;
import com.dailyforge.workout.api.WorkoutDtos.SetWriteResponse;
import com.dailyforge.workout.api.WorkoutDtos.UpdateSetRequest;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.workout.domain.CardioDetails;
import com.dailyforge.workout.domain.WorkoutBoardService;
import com.dailyforge.workout.domain.WorkoutCompletionService;
import com.dailyforge.workout.domain.WorkoutSession;
import com.dailyforge.workout.domain.WorkoutSetService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Sessions and sets — the tracker itself (spec §8.3). */
@RestController
@RequestMapping("/api/v1/workouts")
public class WorkoutController {

    private final WorkoutSetService setService;
    private final WorkoutBoardService board;
    private final CurrentUser currentUser;
    private final DayService dayService;
    private final IdentityService identity;
    private final WorkoutCompletionService completionService;
    private final com.dailyforge.workout.domain.WeeklyVolumeService weeklyVolume;
    private final com.dailyforge.workout.domain.DeloadService deload;
    private final com.dailyforge.workout.domain.WorkoutCoachService coach;
    private final com.dailyforge.workout.domain.MuscleTargetService muscleTargets;
    private final com.dailyforge.points.domain.PointsService points;
    private final com.dailyforge.points.domain.PointsRuleConfigService ruleConfigs;
    private final com.dailyforge.workout.domain.SessionPlanService sessionPlan;
    private final com.dailyforge.workout.domain.SessionSummaryService summaries;

    public WorkoutController(
            WorkoutSetService setService,
            WorkoutBoardService board,
            CurrentUser currentUser,
            DayService dayService,
            IdentityService identity,
            WorkoutCompletionService completionService,
            com.dailyforge.workout.domain.WeeklyVolumeService weeklyVolume,
            com.dailyforge.workout.domain.DeloadService deload,
            com.dailyforge.workout.domain.WorkoutCoachService coach,
            com.dailyforge.workout.domain.MuscleTargetService muscleTargets,
            com.dailyforge.points.domain.PointsService points,
            com.dailyforge.points.domain.PointsRuleConfigService ruleConfigs,
            com.dailyforge.workout.domain.SessionPlanService sessionPlan,
            com.dailyforge.workout.domain.SessionSummaryService summaries) {
        this.sessionPlan = sessionPlan;
        this.summaries = summaries;
        this.muscleTargets = muscleTargets;
        this.points = points;
        this.ruleConfigs = ruleConfigs;
        this.setService = setService;
        this.board = board;
        this.currentUser = currentUser;
        this.dayService = dayService;
        this.identity = identity;
        this.completionService = completionService;
        this.weeklyVolume = weeklyVolume;
        this.deload = deload;
        this.coach = coach;
    }

    /** The AI coach for a plan day: a pre-workout note, plateau/deload/swap alerts, muscle gaps. */
    @GetMapping("/coach")
    public com.dailyforge.workout.domain.WorkoutCoachService.Coaching coach(
            @RequestParam UUID planId, @RequestParam int dayIndex, @RequestParam(required = false) LocalDate date) {
        UUID userId = currentUser.require();
        LocalDate resolved = date != null ? date : dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
        return coach.coach(userId, planId, dayIndex, resolved);
    }

    /**
     * Marks the week containing {@code date} as a deload, or takes it back. Not a
     * structural change: it is a choice about this week's training, so it works with
     * "Enable edit" off.
     */
    @PutMapping("/deload")
    public WorkoutDtos.DeloadResponse setDeload(@Valid @RequestBody WorkoutDtos.DeloadRequest request) {
        UUID userId = currentUser.require();
        deload.set(userId, request.date(), request.deload());
        return new WorkoutDtos.DeloadResponse(
                com.dailyforge.workout.domain.WeeklyVolumeService.mondayOf(request.date()), request.deload());
    }

    /** Sets per muscle for the Monday-to-Sunday week containing {@code date} (today if omitted). */
    @GetMapping("/weekly-volume")
    public WorkoutDtos.WeeklyVolumeResponse weeklyVolume(@RequestParam(required = false) LocalDate date) {
        UUID userId = currentUser.require();
        LocalDate resolved = date != null ? date : dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
        return volumeResponse(userId, resolved, muscleTargets.targets(userId, resolved));
    }

    public record MuscleTargetRequest(int min, int max) {}

    /** The user's own range for a muscle; kept, never overwritten by the AI's monthly check. */
    @org.springframework.web.bind.annotation.PutMapping("/muscle-targets/{muscle}")
    public WorkoutDtos.WeeklyVolumeResponse setMuscleTarget(
            @PathVariable String muscle, @RequestBody MuscleTargetRequest request) {
        UUID userId = currentUser.require();
        LocalDate today = dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
        var targets = muscleTargets.set(userId, muscle, request.min(), request.max());
        points.reconcile(userId, new com.dailyforge.points.domain.ReconcileScope.MuscleWeek(
                userId, com.dailyforge.workout.domain.WeeklyVolumeService.mondayOf(today)));
        return volumeResponse(userId, today, targets);
    }

    private WorkoutDtos.WeeklyVolumeResponse volumeResponse(
            UUID userId, LocalDate date, java.util.Map<String, com.dailyforge.workout.domain.MuscleTargetService.Target> targets) {
        var each = ruleConfigs.getSystemDefault("MUSCLE_TARGET");
        var all = ruleConfigs.getSystemDefault("MUSCLE_TARGET_ALL");
        return WorkoutDtos.WeeklyVolumeResponse.of(
                weeklyVolume.forWeekOf(userId, date), targets,
                each.enabled() ? each.getInt("points") : 0, all.enabled() ? all.getInt("points") : 0);
    }

    /**
     * {@code date} is optional: omitting it asks for "today" as resolved server-side
     * (spec §4.2 — only the server knows the user's local date), the same contract the
     * habit board's {@code GET /habits/board} uses for the same reason.
     */
    @GetMapping("/session")
    public SessionResponse getSession(
            @RequestParam(required = false) LocalDate date,
            @RequestParam(required = false) UUID planId,
            @RequestParam(required = false) Integer dayIndex) {
        UUID userId = currentUser.require();
        LocalDate resolved = date != null ? date : dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
        WorkoutSession session = setService.getOrCreateSession(userId, resolved, planId, dayIndex);
        List<ExerciseBoardEntry> exercises =
                board.board(userId, session).stream()
                        .map(
                                be ->
                                        new ExerciseBoardEntry(
                                                be.exercise().getId(),
                                                be.exercise().getName(),
                                                be.exercise().getKind(),
                                                be.exercise().getEquipment(),
                                                be.exercise().getMuscleGroups(),
                                                be.exercise().getSecondaryMuscles(),
                                                be.exercise().getMeasure(),
                                                be.exercise().isElite(),
                                                PrResponse.of(be.recentPr()),
                                                PrResponse.of(be.lifetimePr()),
                                                be.sets().stream().map(SetResponse::of).toList(),
                                                be.exercise().isOwnedBy(userId),
                                                be.exercise().getVersion(),
                                                be.completedAt(),
                                                be.skipped(),
                                                be.skipReason(),
                                                be.targetSets(),
                                                be.targetReps(),
                                                be.targetRepsMax(),
                                                be.notes(),
                                                WorkoutDtos.ProgressionResponse.of(be.progression()),
                                                be.planExerciseId(),
                                                be.restSeconds(),
                                                be.stalled(),
                                                be.swappedFrom() == null ? null : be.swappedFrom().getId(),
                                                be.swappedFrom() == null ? null : be.swappedFrom().getName(),
                                                be.superset() == null ? null : be.superset().exerciseId(),
                                                be.superset() != null && be.superset().inPlan(),
                                                be.planSwaps()))
                        .toList();
        return new SessionResponse(
                session.getId(),
                session.getOccurredOn(),
                session.getPlanId(),
                session.getDayIndex(),
                session.isCompleted(),
                exercises,
                deload.isDeload(userId, session.getOccurredOn()),
                WorkoutDtos.SummaryResponse.of(summaries.summary(session)));
    }

    /**
     * "I am finished with this exercise." Carries no points of its own: the work was
     * already paid for when the sets were logged. The response still carries a points
     * envelope, because the last exercise marked complete finishes the session, and that
     * is a celebration.
     */
    @PostMapping("/sessions/{sessionId}/exercises/{exerciseId}/complete")
    public WorkoutDtos.CompletionResponse completeExercise(@PathVariable UUID sessionId, @PathVariable UUID exerciseId) {
        return WorkoutDtos.CompletionResponse.of(completionService.markComplete(sessionId, exerciseId, currentUser.require()));
    }

    /** Swaps a planned exercise for another, for this session only. */
    @PostMapping("/sessions/{sessionId}/exercises/{exerciseId}/swap")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void swapExercise(@PathVariable UUID sessionId, @PathVariable UUID exerciseId, @Valid @RequestBody WorkoutDtos.SwapRequest request) {
        sessionPlan.swapFor(currentUser.require(), sessionId, exerciseId, request.substituteExerciseId());
    }

    /** Takes a swap back, by the planned or the swapped-in exercise. */
    @DeleteMapping("/sessions/{sessionId}/exercises/{exerciseId}/swap")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unswapExercise(@PathVariable UUID sessionId, @PathVariable UUID exerciseId) {
        sessionPlan.unswapFor(currentUser.require(), sessionId, exerciseId);
    }

    /** Pairs two exercises as a superset for this session only. */
    @PostMapping("/sessions/{sessionId}/supersets")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void pairForToday(@PathVariable UUID sessionId, @Valid @RequestBody WorkoutDtos.SupersetRequest request) {
        sessionPlan.pairFor(currentUser.require(), sessionId, request.firstExerciseId(), request.secondExerciseId());
    }

    @DeleteMapping("/sessions/{sessionId}/supersets/{exerciseId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unpairForToday(@PathVariable UUID sessionId, @PathVariable UUID exerciseId) {
        sessionPlan.unpairFor(currentUser.require(), sessionId, exerciseId);
    }

    /** Skips an exercise for this session; undone with the DELETE below, like reopening. */
    @PostMapping("/sessions/{sessionId}/exercises/{exerciseId}/skip")
    public WorkoutDtos.CompletionResponse skipExercise(
            @PathVariable UUID sessionId,
            @PathVariable UUID exerciseId,
            @org.springframework.web.bind.annotation.RequestBody(required = false) WorkoutDtos.SkipRequest request) {
        return WorkoutDtos.CompletionResponse.of(
                completionService.skip(sessionId, exerciseId, currentUser.require(), request == null ? null : request.reason()));
    }

    @DeleteMapping("/sessions/{sessionId}/exercises/{exerciseId}/complete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reopenExercise(@PathVariable UUID sessionId, @PathVariable UUID exerciseId) {
        completionService.clearComplete(sessionId, exerciseId, currentUser.require());
    }

    @PostMapping("/sets")
    public SetWriteResponse logSet(@Valid @RequestBody LogSetRequest request) {
        UUID userId = currentUser.require();
        var write =
                setService.logSet(
                        userId,
                        request.date(),
                        request.exerciseId(),
                        request.planId(),
                        request.dayIndex(),
                        request.enteredWeight(),
                        request.weightMode(),
                        request.addedWeight(),
                        request.reps(),
                        request.clientId(),
                        new CardioDetails(request.inclinePct(), request.speedKmh(), request.distanceKm()));
        return SetWriteResponse.of(write.set(), write.points());
    }

    @PatchMapping("/sets/{id}")
    public SetWriteResponse updateSet(
            @PathVariable UUID id,
            @RequestHeader(value = "If-Match", required = false) Long ifMatch,
            @Valid @RequestBody UpdateSetRequest request) {
        UUID userId = currentUser.require();
        StaleWrite.check(ifMatch, setService.requireOwned(id, userId).getVersion(), "That set");
        var write =
                setService.updateSet(userId, id, request.enteredWeight(), request.weightMode(), request.addedWeight(), request.reps(),
                        new CardioDetails(request.inclinePct(), request.speedKmh(), request.distanceKm()));
        return SetWriteResponse.of(write.set(), write.points());
    }

    @DeleteMapping("/sets/{id}")
    public DeleteSetResponse deleteSet(@PathVariable UUID id) {
        UUID userId = currentUser.require();
        PointsResult result = setService.deleteSet(userId, id);
        return DeleteSetResponse.of(result);
    }
}
