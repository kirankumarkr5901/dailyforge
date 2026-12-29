package com.dailyforge.habit.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.habit.repo.HabitLogRepository;
import com.dailyforge.habit.repo.HabitStreakRepository;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.PointsRuleConfigService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The read model behind {@code GET /habits/board?date=} — one call, everything the
 * tracker needs (spec §10: no N+1 waterfalls). The bonus hint strip is computed here,
 * server-side, per spec §8.4: the frontend never decides what is about to be earned.
 */
@Service
public class HabitBoardService {

    private final HabitService habits;
    private final HabitLogRepository logs;
    private final HabitStreakRepository streaks;
    private final HabitLogService habitLogService;
    private final IdentityService identity;
    private final DayService dayService;
    private final PointsRuleConfigService ruleConfigs;
    private final HabitPauseService pauses;
    private final HabitWeekTargets weekTargets;

    public HabitBoardService(
            HabitService habits,
            HabitLogRepository logs,
            HabitStreakRepository streaks,
            HabitLogService habitLogService,
            IdentityService identity,
            DayService dayService,
            PointsRuleConfigService ruleConfigs,
            HabitPauseService pauses,
            HabitWeekTargets weekTargets) {
        this.pauses = pauses;
        this.weekTargets = weekTargets;
        this.habits = habits;
        this.logs = logs;
        this.streaks = streaks;
        this.habitLogService = habitLogService;
        this.identity = identity;
        this.dayService = dayService;
        this.ruleConfigs = ruleConfigs;
    }

    @Transactional(readOnly = true)
    public HabitBoard board(UUID userId, LocalDate date) {
        ZoneId zone = identity.zoneOf(userId);
        LocalDate today = dayService.today(zone);

        List<Habit> active =
                habits.listVisible(userId).stream().filter(habit -> habit.isScheduledOn(date)).toList();

        List<HabitBoardEntry> entries = new ArrayList<>();
        List<HintCandidate> hintCandidates = new ArrayList<>();
        int maxExponent = ruleConfigs.getSystemDefault("HABIT_CONSISTENCY").getInt("maxExponent");

        HabitPauseService.Paused paused = pauses.on(userId, date);
        LocalDate monday = HabitWeekTargets.monday(date);

        for (Habit habit : active) {
            var log = logs.findByHabitIdAndOccurredOn(habit.getId(), date);
            boolean done = log.map(HabitLog::getState).map(s -> s == HabitLogState.DONE).orElse(false);

            if (!done && paused.covers(habit.getId())) {
                continue; // a day off: nothing to tick, nothing missed
            }
            HabitDayState state = stateFor(date, today, done);
            Integer target = habit.isWeekly() ? HabitWeekTargets.on(weekTargets.of(habit.getId()), date) : null;
            int doneThisWeek = 0;
            if (target != null) {
                LocalDate sunday = monday.plusDays(6);
                doneThisWeek = (int) habitLogService.countDoneBetween(habit.getId(), monday, sunday.isAfter(today) ? today : sunday);
                int daysLeft = 7 - (int) java.time.temporal.ChronoUnit.DAYS.between(monday, date);
                // Due today only when every day left is needed; otherwise it can wait.
                if (state == HabitDayState.MISSED
                        || (state == HabitDayState.PENDING && (doneThisWeek >= target || target - doneThisWeek < daysLeft))) {
                    state = HabitDayState.FLEX;
                }
            }
            var streak = streaks.findById(habit.getId());
            int currentStreak = streak.map(HabitStreak::getCurrentStreak).orElse(0);
            int bestStreak = streak.map(HabitStreak::getBestStreak).orElse(0);

            entries.add(
                    new HabitBoardEntry(
                            habit.getId(),
                            habit.getName(),
                            habit.getIcon(),
                            habit.getPoints(),
                            habit.getType(),
                            state,
                            state == HabitDayState.PLANNED && done,
                            currentStreak,
                            bestStreak,
                            habitLogService.isEditable(habit, date),
                            target,
                            doneThisWeek));

            // Only today's un-ticked habits are candidates for the hint — it tells you
            // what ticking *right now* would achieve, not a hypothetical for another day.
            if (target != null) {
                if (date.isEqual(today) && !done && doneThisWeek == target - 1) {
                    hintCandidates.add(new HintCandidate(habit.getName(), currentStreak + 1, HabitStreakCalculator.bonusAmount(
                            habit.getBaseBonus(), habit.getBonusMultiplier(), currentStreak + 1, maxExponent), "week"));
                }
            } else if (date.isEqual(today) && !done) {
                int reachedStreak = currentStreak + 1;
                if (reachedStreak % 7 == 0) {
                    int n = reachedStreak / 7;
                    int amount =
                            HabitStreakCalculator.bonusAmount(habit.getBaseBonus(), habit.getBonusMultiplier(), n, maxExponent);
                    hintCandidates.add(new HintCandidate(habit.getName(), reachedStreak, amount, "day"));
                }
            }
        }

        return new HabitBoard(date, entries, buildHint(hintCandidates));
    }

    private HabitDayState stateFor(LocalDate date, LocalDate today, boolean done) {
        if (date.isAfter(today)) {
            return HabitDayState.PLANNED;
        }
        if (done) {
            return HabitDayState.DONE;
        }
        return date.isEqual(today) ? HabitDayState.PENDING : HabitDayState.MISSED;
    }

    private record HintCandidate(String habitName, int reachedStreak, int amount, String unit) {}

    /** Groups habits that would reach the same streak length at the same bonus, per spec's own example. */
    private String buildHint(List<HintCandidate> candidates) {
        if (candidates.isEmpty()) {
            return null;
        }

        Map<String, List<HintCandidate>> grouped =
                candidates.stream()
                        .collect(
                                java.util.stream.Collectors.groupingBy(
                                        c -> c.reachedStreak() + c.unit() + ":" + c.amount(), java.util.LinkedHashMap::new, java.util.stream.Collectors.toList()));

        List<String> sentences = new ArrayList<>();
        for (List<HintCandidate> group : grouped.values()) {
            String names = String.join(" and ", group.stream().map(HintCandidate::habitName).toList());
            int reached = group.get(0).reachedStreak();
            int amount = group.get(0).amount();
            sentences.add(
                    "Ticking "
                            + names
                            + " today reaches a "
                            + reached
                            + "-" + group.get(0).unit() + " streak: +"
                            + amount
                            + (group.size() > 1 ? " each" : ""));
        }
        return String.join("; ", sentences) + ".";
    }
}
