package com.dailyforge.goal.domain;

import com.dailyforge.goal.repo.GoalRepository;
import com.dailyforge.points.domain.RolloverParticipant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Expired incomplete goals move to FAILED at rollover with no penalty" (spec §8.6).
 * Idempotent by construction: once a goal is FAILED it no longer matches the
 * {@code status = ACTIVE} filter, so re-running this for the same date is a no-op. A
 * habit goal that reached its streak stays ACTIVE (claimable) and is just looked at again.
 */
@Component
public class GoalRolloverParticipant implements RolloverParticipant {

    private final GoalRepository goals;
    private final GoalService goalService;

    public GoalRolloverParticipant(GoalRepository goals, GoalService goalService) {
        this.goals = goals;
        this.goalService = goalService;
    }

    @Override
    @Transactional
    public void onDayClosed(UUID userId, LocalDate closedDate) {
        for (Goal goal : goals.findAllByUserIdAndStatusAndEndDateLessThanEqual(userId, GoalStatus.ACTIVE, closedDate)) {
            goalService.settleEnded(goal);
        }
    }
}
