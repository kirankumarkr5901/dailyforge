package com.dailyforge.run.domain;

import com.dailyforge.identity.domain.IdentityService;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The user's weekly running load, as of their own today. */
@Service
public class RunLoadService {

    private final RunService runs;
    private final IdentityService identity;

    public RunLoadService(RunService runs, IdentityService identity) {
        this.runs = runs;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public RunLoad.Load load(UUID userId) {
        LocalDate today = identity.today(userId);
        LocalDate from = RunLoad.mondayOf(today).minusWeeks(RunLoad.WEEKS - 1L);
        return RunLoad.compute(runs.list(userId, from, today.plusDays(6)), today);
    }
}
