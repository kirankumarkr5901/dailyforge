package com.dailyforge.nutrition.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.nutrition.domain.DietBreakService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Diet breaks: the suggestion after about 10 weeks of cutting, and the two weeks at maintenance. */
@RestController
@RequestMapping("/api/v1/diet-break")
public class DietBreakController {

    private final DietBreakService breaks;
    private final CurrentUser currentUser;

    public DietBreakController(DietBreakService breaks, CurrentUser currentUser) {
        this.breaks = breaks;
        this.currentUser = currentUser;
    }

    @GetMapping
    public DietBreakService.Status status() {
        return breaks.status(currentUser.require());
    }

    @PostMapping("/start")
    public DietBreakService.Status start() {
        return breaks.start(currentUser.require());
    }

    @PostMapping("/end")
    public DietBreakService.Status end() {
        return breaks.end(currentUser.require());
    }

    @PostMapping("/snooze")
    public DietBreakService.Status snooze() {
        return breaks.snooze(currentUser.require());
    }
}
