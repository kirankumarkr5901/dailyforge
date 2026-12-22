package com.dailyforge.goal.api;

import com.dailyforge.common.security.StructuralChange;
import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.goal.api.GoalDtos.AdjustProgressRequest;
import com.dailyforge.goal.api.GoalDtos.CreateGoalRequest;
import com.dailyforge.goal.api.GoalDtos.EndingRequest;
import com.dailyforge.goal.api.GoalDtos.ExtendGoalRequest;
import com.dailyforge.goal.api.GoalDtos.UpdateGoalRequest;
import com.dailyforge.goal.api.GoalDtos.GoalResponse;
import com.dailyforge.goal.domain.Goal;
import com.dailyforge.goal.domain.GoalCheckpoints;
import com.dailyforge.goal.domain.GoalService;
import com.dailyforge.goal.domain.GoalStatus;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Goals (spec §8.6). */
@RestController
@RequestMapping("/api/v1/goals")
public class GoalController {

    private final GoalService goalService;
    private final GoalCheckpoints checkpoints;
    private final CurrentUser currentUser;

    public GoalController(GoalService goalService, GoalCheckpoints checkpoints, CurrentUser currentUser) {
        this.checkpoints = checkpoints;
        this.goalService = goalService;
        this.currentUser = currentUser;
    }

    @GetMapping
    public List<GoalResponse> list(@RequestParam(required = false) GoalStatus status) {
        UUID user = currentUser.require();
        LocalDate today = goalService.today(user);
        return goalService.list(user, status).stream().map(g -> view(g, today)).toList();
    }

    private GoalResponse view(Goal goal) {
        return view(goal, goalService.today(goal.getUserId()));
    }

    private GoalResponse view(Goal goal, LocalDate today) {
        return GoalResponse.of(goal, today, goal.isYearGoal() ? checkpoints.reached(goal.getId()) : Map.of());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @StructuralChange
    public GoalResponse create(@Valid @RequestBody CreateGoalRequest request) {
        var goal =
                goalService.create(
                        currentUser.require(),
                        request.title().trim(),
                        request.description(),
                        request.kind(),
                        request.periodType(),
                        request.startDate(),
                        request.targetDate(),
                        request.rewardPoints(),
                        request.habitId(),
                        request.exerciseId(),
                        request.targetValue(),
                        request.unit(),
                        request.nutritionMetric(),
                        new GoalService.Extras(request.why(), Boolean.TRUE.equals(request.yearGoal())));
        return view(goal);
    }

    @PostMapping("/{id}/complete")
    public GoalResponse complete(@PathVariable UUID id) {
        return view(goalService.complete(id, currentUser.require()));
    }

    @PostMapping("/{id}/progress")
    public GoalResponse adjustProgress(@PathVariable UUID id, @Valid @RequestBody AdjustProgressRequest request) {
        return view(goalService.adjustProgress(id, currentUser.require(), request.delta()));
    }

    /** The full-screen ending was shown (or a reason picked): not a structural change, so it works with editing off. */
    @PostMapping("/{id}/ending")
    public GoalResponse ending(@PathVariable UUID id, @RequestBody EndingRequest request) {
        return view(goalService.seeEnding(id, currentUser.require(), request.missReason()));
    }

    @PostMapping("/{id}/reopen")
    public GoalResponse reopen(@PathVariable UUID id) {
        return view(goalService.reopen(id, currentUser.require()));
    }

    @PostMapping("/{id}/extend")
    @StructuralChange
    public GoalResponse extend(@PathVariable UUID id, @Valid @RequestBody ExtendGoalRequest request) {
        return view(goalService.extend(id, currentUser.require(), request.newEndDate()));
    }

    @PatchMapping("/{id}")
    @StructuralChange
    public GoalResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateGoalRequest request) {
        return view(
                goalService.update(
                        id,
                        currentUser.require(),
                        request.title() != null ? request.title().trim() : null,
                        request.description(),
                        request.targetDate(),
                        request.rewardPoints(),
                        request.targetValue(),
                        request.why()));
    }

    @PatchMapping("/{id}/archive")
    @StructuralChange
    public GoalResponse archive(@PathVariable UUID id) {
        return view(goalService.archive(id, currentUser.require()));
    }

    @PatchMapping("/{id}/unarchive")
    @StructuralChange
    public GoalResponse unarchive(@PathVariable UUID id) {
        return view(goalService.unarchive(id, currentUser.require()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @StructuralChange
    public void delete(@PathVariable UUID id) {
        goalService.delete(id, currentUser.require());
    }
}
