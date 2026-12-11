package com.dailyforge.goal.domain;

import com.dailyforge.points.domain.DesiredEntry;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.ReconcileScope;
import com.dailyforge.points.domain.ReconciliationCalculator;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Benchmark rewards (owner decision): target reached once per test, a new best and an
 * on-time re-test at most once per test per window. Recomputed from the results, so a
 * deleted set or run takes its reward back.
 */
@Component
public class BenchmarkReconciliationCalculator implements ReconciliationCalculator<ReconcileScope.Benchmark> {

    public static final String SOURCE_TYPE = "BENCHMARK";

    private final BenchmarkService benchmarks;
    private final PointsRuleConfigService ruleConfigs;

    public BenchmarkReconciliationCalculator(BenchmarkService benchmarks, PointsRuleConfigService ruleConfigs) {
        this.benchmarks = benchmarks;
        this.ruleConfigs = ruleConfigs;
    }

    static UUID sourceIdFor(UUID userId, String testKey, String kind, int window) {
        return UUID.nameUUIDFromBytes(("benchmark:" + userId + ":" + testKey + ":" + kind + ":" + window)
                .getBytes(StandardCharsets.UTF_8));
    }

    static String ruleFor(String kind) {
        return switch (kind) {
            case "target" -> "BENCHMARK_TARGET";
            case "best" -> "BENCHMARK_BEST";
            default -> "BENCHMARK_ON_TIME";
        };
    }

    @Override
    public Class<ReconcileScope.Benchmark> scopeType() {
        return ReconcileScope.Benchmark.class;
    }

    @Override
    public String sourceType() {
        return SOURCE_TYPE;
    }

    @Override
    public List<DesiredEntry> desiredEntries(ReconcileScope.Benchmark scope) {
        List<DesiredEntry> out = new ArrayList<>();
        for (BenchmarkService.Award a : benchmarks.awards(scope.userId())) {
            String rule = ruleFor(a.kind());
            var config = ruleConfigs.getSystemDefault(rule);
            int amount = config.enabled() ? config.getInt("points") : 0;
            if (amount <= 0) {
                continue;
            }
            String what = switch (a.kind()) {
                case "target" -> "target reached";
                case "best" -> "new best";
                default -> "tested on time";
            };
            out.add(new DesiredEntry(a.on(), PointsCategory.GOAL, rule, amount, SOURCE_TYPE,
                    sourceIdFor(scope.userId(), a.test().key(), a.kind(), a.window()),
                    a.test().title() + ": " + what));
        }
        return out;
    }

    /** Every id a result could earn: each test's target, and both window rewards for every window to tomorrow. */
    @Override
    public Set<UUID> sourceIdsInScope(ReconcileScope.Benchmark scope) {
        Set<UUID> ids = new HashSet<>();
        LocalDate tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1);
        for (BenchmarkService.Test t : BenchmarkService.TESTS) {
            ids.add(sourceIdFor(scope.userId(), t.key(), "target", 0));
            for (int w = 0; w <= BenchmarkService.window(t, tomorrow); w++) {
                ids.add(sourceIdFor(scope.userId(), t.key(), "best", w));
                ids.add(sourceIdFor(scope.userId(), t.key(), "ontime", w));
            }
        }
        return ids;
    }
}
