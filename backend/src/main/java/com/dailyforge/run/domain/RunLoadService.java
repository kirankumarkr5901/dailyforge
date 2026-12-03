package com.dailyforge.run.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The user's weekly running load, as of their own today. */
@Service
public class RunLoadService {

    private final RunService runs;
    private final DayService dayService;
    private final IdentityService identity;

    public RunLoadService(RunService runs, DayService dayService, IdentityService identity) {
        this.runs = runs;
        this.dayService = dayService;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public RunLoad.Load load(UUID userId) {
        LocalDate today = dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
        LocalDate from = RunLoad.mondayOf(today).minusWeeks(RunLoad.WEEKS - 1L);
        return RunLoad.compute(runs.list(userId, from, today.plusDays(6)), today);
    }
}
