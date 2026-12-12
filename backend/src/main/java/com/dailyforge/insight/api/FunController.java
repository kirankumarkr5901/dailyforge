package com.dailyforge.insight.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.insight.domain.FunService;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The fun stats (owner decisions 2026-12-12): read-only, nothing here moves points. */
@RestController
@RequestMapping("/api/v1/fun")
public class FunController {

    private final FunService fun;
    private final CurrentUser currentUser;

    public FunController(FunService fun, CurrentUser currentUser) {
        this.fun = fun;
        this.currentUser = currentUser;
    }

    /** {@code month}: any day in the month; omitted means this month. */
    @GetMapping("/totals")
    public FunService.FunTotals totals(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate month) {
        UUID userId = currentUser.require();
        return fun.totals(userId, month != null ? month : fun.today(userId));
    }

    @GetMapping("/forecast")
    public FunService.Forecast forecast() {
        return fun.forecast(currentUser.require());
    }

    /** 204 when neither a year nor a month ago has anything to compare. */
    @GetMapping("/on-this-day")
    public ResponseEntity<FunService.OnThisDay> onThisDay() {
        FunService.OnThisDay day = fun.onThisDay(currentUser.require());
        return day == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(day);
    }

    @GetMapping("/ember")
    public FunService.Ember ember() {
        return fun.ember(currentUser.require());
    }

    /** {@code month}: any day in the month; omitted means last month. */
    @GetMapping("/wrapped")
    public FunService.Wrapped wrapped(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate month) {
        UUID userId = currentUser.require();
        return fun.wrapped(userId, month != null ? month : fun.today(userId).minusMonths(1));
    }
}
