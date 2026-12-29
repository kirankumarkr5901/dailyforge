package com.dailyforge.insight.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.insight.domain.FunService;
import com.dailyforge.insight.domain.YearWrappedService;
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
    private final YearWrappedService yearWrapped;
    private final CurrentUser currentUser;

    public FunController(FunService fun, YearWrappedService yearWrapped, CurrentUser currentUser) {
        this.yearWrapped = yearWrapped;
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

    /** {@code year}: omitted means the year last month was in, so January still tells the old year. */
    @GetMapping("/wrapped/year")
    public YearWrappedService.YearWrapped wrappedYear(@RequestParam(required = false) Integer year) {
        UUID userId = currentUser.require();
        int y = year != null ? year : fun.today(userId).minusMonths(1).getYear();
        if (y < 2000 || y > 2100) {
            throw com.dailyforge.common.error.ApiException.outOfRange("year", "Pick a real year.");
        }
        return yearWrapped.wrapped(userId, y);
    }

    /** {@code month}: any day in the month; omitted means last month. */
    @GetMapping("/wrapped")
    public FunService.Wrapped wrapped(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate month) {
        UUID userId = currentUser.require();
        return fun.wrapped(userId, month != null ? month : fun.today(userId).minusMonths(1));
    }
}
