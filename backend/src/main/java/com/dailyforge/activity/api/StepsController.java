package com.dailyforge.activity.api;

import com.dailyforge.activity.domain.StepsService;
import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Daily steps (owner request): read a day, or set its count. */
@RestController
@RequestMapping("/api/v1/steps")
public class StepsController {

    private final StepsService steps;
    private final CurrentUser currentUser;

    public StepsController(StepsService steps, CurrentUser currentUser) {
        this.steps = steps;
        this.currentUser = currentUser;
    }

    public record SetRequest(Integer steps) {}

    public record WriteResponse(StepsService.Day day, PointsEnvelope points) {}

    /** The day's steps; today when no date is given. */
    @GetMapping
    public StepsService.Day get(@RequestParam(required = false) LocalDate date) {
        UUID userId = currentUser.require();
        return steps.get(userId, date != null ? date : steps.today(userId));
    }

    @PutMapping("/{date}")
    public WriteResponse set(@PathVariable LocalDate date, @RequestBody SetRequest request) {
        UUID userId = currentUser.require();
        var write = steps.set(userId, date, request == null || request.steps() == null ? -1 : request.steps());
        return new WriteResponse(write.day(), PointsEnvelope.of(write.points()));
    }
}
