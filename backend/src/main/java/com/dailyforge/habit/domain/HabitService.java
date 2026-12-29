package com.dailyforge.habit.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.habit.repo.HabitLogRepository;
import com.dailyforge.habit.repo.HabitRepository;
import com.dailyforge.habit.repo.HabitStreakRepository;
import com.dailyforge.points.domain.PointsRuleConfigService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Create, edit, reorder, archive. No points logic lives here — that is entirely the
 * reconciler's job, driven off {@code habit_log} — this only shapes the habit's own
 * configuration.
 */
@Service
public class HabitService {

    private final HabitRepository habits;
    private final HabitLogRepository logs;
    private final HabitStreakRepository streaks;
    private final PointsRuleConfigService ruleConfigs;
    private final HabitWeekTargets weekTargets;

    public HabitService(
            HabitRepository habits,
            HabitLogRepository logs,
            HabitStreakRepository streaks,
            PointsRuleConfigService ruleConfigs,
            HabitWeekTargets weekTargets) {
        this.weekTargets = weekTargets;
        this.habits = habits;
        this.logs = logs;
        this.streaks = streaks;
        this.ruleConfigs = ruleConfigs;
    }

    @Transactional(readOnly = true)
    public List<Habit> listActive(UUID userId) {
        return habits.findAllByUserIdAndArchivedAtIsNullOrderBySortOrderAsc(userId);
    }

    /** Active habits the person sees and ticks: without the hidden ones exercise challenges own. */
    @Transactional(readOnly = true)
    public List<Habit> listVisible(UUID userId) {
        return listActive(userId).stream().filter(h -> !h.isHidden()).toList();
    }

    /** Including archived ones — a habit archived last week must not erase last month's
     * recap of what it earned while still active (exposed for the milestone recap). */
    @Transactional(readOnly = true)
    public List<Habit> listAll(UUID userId) {
        return habits.findAllByUserIdOrderBySortOrderAsc(userId);
    }

    @Transactional(readOnly = true)
    public Habit requireOwned(UUID habitId, UUID userId) {
        return habits.findByIdAndUserId(habitId, userId).orElseThrow(() -> ApiException.notFound("That habit"));
    }

    /** Whether the commitment-bonus prompt is even relevant yet ("asked once, at the first habit's creation"). */
    @Transactional(readOnly = true)
    public boolean isFirstHabit(UUID userId) {
        return !habits.existsByUserIdAndArchivedAtIsNull(userId);
    }

    @Transactional
    public Habit create(
            UUID userId,
            String name,
            String icon,
            int points,
            HabitType type,
            int penaltyPoints,
            Integer baseBonus,
            BigDecimal bonusMultiplier,
            int scheduleDays,
            LocalDate today) {

        // Defaults come from configuration (spec §5.4: baseBonus 20, multiplier 1.5),
        // never hardcoded here — a habit that does not override them still traces its
        // starting point back to points_rule_config.
        var consistencyConfig = ruleConfigs.getSystemDefault("HABIT_CONSISTENCY");
        int resolvedBaseBonus = baseBonus != null ? baseBonus : consistencyConfig.getInt("defaultBaseBonus");
        BigDecimal resolvedMultiplier =
                bonusMultiplier != null
                        ? bonusMultiplier
                        : BigDecimal.valueOf(consistencyConfig.getDouble("defaultMultiplier"));

        int nextSort = habits.findAllByUserIdOrderBySortOrderAsc(userId).size();

        Habit habit =
                Habit.create(
                        userId,
                        name,
                        icon,
                        points,
                        type,
                        penaltyPoints,
                        resolvedBaseBonus,
                        resolvedMultiplier,
                        scheduleDays,
                        today,
                        nextSort);
        habits.save(habit);
        streaks.save(HabitStreak.empty(habit.getId()));
        return habit;
    }

    /** Turns a habit just created into an "N times a week" one. */
    @Transactional
    public Habit makeWeekly(UUID habitId, UUID userId, int times) {
        Habit habit = requireOwned(habitId, userId);
        requireTimes(times);
        if (logs.existsByHabitId(habitId)) {
            throw ApiException.outOfRange("timesPerWeek", "A habit you've already ticked can't change to times a week. Make a new one.");
        }
        habit.setTimesPerWeek(times);
        habits.saveAndFlush(habit);
        weekTargets.set(habitId, HabitWeekTargets.monday(habit.getActiveFrom()), times);
        return habit;
    }

    /** A new target starts this week if nothing is ticked yet, else next Monday; past weeks keep theirs. */
    @Transactional
    public Habit updateTimesPerWeek(UUID habitId, UUID userId, int times, LocalDate today) {
        Habit habit = requireOwned(habitId, userId);
        requireTimes(times);
        if (!habit.isWeekly()) {
            throw ApiException.outOfRange("timesPerWeek", "This habit has fixed days. Make a new one for times a week.");
        }
        if (habit.getTimesPerWeek() != times) {
            LocalDate monday = HabitWeekTargets.monday(today);
            boolean ticked = logs.countByHabitIdAndOccurredOnBetweenAndState(habitId, monday, monday.plusDays(6), HabitLogState.DONE) > 0;
            habit.setTimesPerWeek(times);
            habits.saveAndFlush(habit);
            weekTargets.set(habitId, ticked ? monday.plusWeeks(1) : monday, times);
        }
        return habit;
    }

    private static void requireTimes(int times) {
        if (times < 1 || times > 6) {
            throw ApiException.outOfRange("timesPerWeek", "Pick 1 to 6 times a week.");
        }
    }

    @Transactional
    public Habit update(
            UUID habitId,
            UUID userId,
            String name,
            String icon,
            Integer points,
            HabitType type,
            Integer penaltyPoints,
            Integer scheduleDays) {
        Habit habit = requireOwned(habitId, userId);

        if (name != null) {
            habit.rename(name);
        }
        if (icon != null) {
            habit.updateIcon(icon);
        }
        if (points != null) {
            habit.updatePoints(points);
        }
        if (type != null) {
            habit.updateType(type, penaltyPoints != null ? penaltyPoints : habit.getPenaltyPoints());
        }
        if (scheduleDays != null && !habit.isWeekly()) {
            habit.updateSchedule(scheduleDays);
        }

        habits.save(habit);
        return habit;
    }

    @Transactional
    public void reorder(UUID userId, List<UUID> orderedIds) {
        for (int i = 0; i < orderedIds.size(); i++) {
            Habit habit = requireOwned(orderedIds.get(i), userId);
            habit.updateSortOrder(i);
            habits.save(habit);
        }
    }

    /** A habit with logs is archived rather than deleted, so its history and past points survive. */
    @Transactional
    public void deleteOrArchive(UUID habitId, UUID userId) {
        Habit habit = requireOwned(habitId, userId);

        if (logs.existsByHabitId(habit.getId())) {
            habit.archive(Instant.now());
            habits.save(habit);
        } else {
            streaks.deleteById(habit.getId());
            habits.delete(habit);
        }
    }
}
