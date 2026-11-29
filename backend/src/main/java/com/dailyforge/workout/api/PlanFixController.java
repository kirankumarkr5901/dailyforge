package com.dailyforge.workout.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.workout.domain.PlanFixService;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The body map's "Fix my week": AI suggestions for the active plan, applied one at a time. */
@RestController
@RequestMapping("/api/v1/workouts/plan-fixes")
public class PlanFixController {

    private final PlanFixService fixes;
    private final CurrentUser currentUser;
    private final DayService dayService;
    private final IdentityService identity;

    public PlanFixController(PlanFixService fixes, CurrentUser currentUser, DayService dayService, IdentityService identity) {
        this.fixes = fixes;
        this.currentUser = currentUser;
        this.dayService = dayService;
        this.identity = identity;
    }

    public record SuggestRequest(LocalDate date) {}

    @PostMapping
    public PlanFixService.Suggestions suggest(@RequestBody(required = false) SuggestRequest request) {
        UUID userId = currentUser.require();
        LocalDate date = request != null && request.date() != null
                ? request.date()
                : dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
        return fixes.suggest(userId, date);
    }

    /** Applies one suggestion to the plan for good. Works with "Enable edit" off, like the other AI changes. */
    @PostMapping("/apply")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void apply(@RequestBody PlanFixService.Fix fix) {
        fixes.apply(currentUser.require(), fix);
    }
}
