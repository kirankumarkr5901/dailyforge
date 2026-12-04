package com.dailyforge.nutrition.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.nutrition.domain.NutritionHistoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Calories, protein, water and steps by day, week or month, with targets. */
@RestController
@RequestMapping("/api/v1/nutrition/history")
public class NutritionHistoryController {

    private final NutritionHistoryService history;
    private final CurrentUser currentUser;

    public NutritionHistoryController(NutritionHistoryService history, CurrentUser currentUser) {
        this.history = history;
        this.currentUser = currentUser;
    }

    @GetMapping
    public NutritionHistoryService.History history(
            @RequestParam NutritionHistoryService.Metric metric,
            @RequestParam(defaultValue = "DAY") NutritionHistoryService.Period period) {
        return history.history(currentUser.require(), metric, period);
    }
}
