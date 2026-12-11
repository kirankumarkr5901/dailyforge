package com.dailyforge.goal.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.goal.domain.BenchmarkService;
import com.dailyforge.goal.domain.GoalService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The plan doc's benchmarks, on the Goals page. Recording one is logging, so it isn't locked. */
@RestController
@RequestMapping("/api/v1/benchmarks")
public class BenchmarkController {

    public record ResultResponse(LocalDate on, double value) {
        static ResultResponse of(BenchmarkService.Result r) {
            return r == null ? null : new ResultResponse(r.on(), r.value());
        }
    }

    public record BenchmarkResponse(
            String key,
            String title,
            String how,
            String unit,
            boolean manual,
            boolean lowerIsBetter,
            int everyDays,
            /** Best in the last 4 weeks (or the latest there is). */
            ResultResponse best,
            /** Best in the 4 weeks before. */
            ResultResponse previous,
            LocalDate lastDone,
            LocalDate dueOn,
            String target) {}

    public record RecordRequest(@NotNull BigDecimal value, LocalDate testedOn) {}

    private final BenchmarkService benchmarks;
    private final GoalService goals;
    private final CurrentUser currentUser;
    private final com.dailyforge.points.domain.PointsService points;

    public BenchmarkController(BenchmarkService benchmarks, GoalService goals, CurrentUser currentUser,
            com.dailyforge.points.domain.PointsService points) {
        this.benchmarks = benchmarks;
        this.goals = goals;
        this.currentUser = currentUser;
        this.points = points;
    }

    /**
     * Brings the benchmark rewards up to date (a body weight logged since, or results from
     * before rewards existed). Sets and runs re-check them as they're logged; this covers the rest.
     */
    @PostMapping("/sync")
    public com.dailyforge.points.api.PointsDtos.PointsEnvelope sync() {
        UUID user = currentUser.require();
        return com.dailyforge.points.api.PointsDtos.PointsEnvelope.of(
                points.reconcile(user, new com.dailyforge.points.domain.ReconcileScope.Benchmark(user)));
    }

    @GetMapping
    public List<BenchmarkResponse> list() {
        UUID user = currentUser.require();
        return benchmarks.all(user, goals.today(user)).stream()
                .map(v -> new BenchmarkResponse(
                        v.test().key(),
                        v.test().title(),
                        v.test().how(),
                        v.test().unit(),
                        v.test().kind() == BenchmarkService.Kind.MANUAL,
                        v.test().lowerIsBetter(),
                        v.test().everyDays(),
                        ResultResponse.of(v.best()),
                        ResultResponse.of(v.previous()),
                        v.lastDone(),
                        v.dueOn(),
                        v.target()))
                .toList();
    }

    @PostMapping("/{key}/results")
    @org.springframework.transaction.annotation.Transactional
    public com.dailyforge.points.api.PointsDtos.PointsEnvelope record(@PathVariable String key, @Valid @RequestBody RecordRequest request) {
        UUID user = currentUser.require();
        LocalDate today = goals.today(user);
        benchmarks.record(user, key, request.value(), request.testedOn() == null ? today : request.testedOn(), today);
        return com.dailyforge.points.api.PointsDtos.PointsEnvelope.of(
                points.reconcile(user, new com.dailyforge.points.domain.ReconcileScope.Benchmark(user)));
    }
}
