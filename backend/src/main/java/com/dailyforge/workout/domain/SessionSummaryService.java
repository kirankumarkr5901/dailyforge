package com.dailyforge.workout.domain;

import com.dailyforge.workout.repo.ExerciseRepository;
import com.dailyforge.workout.repo.WorkoutExerciseCompletionRepository;
import com.dailyforge.workout.repo.WorkoutSessionRepository;
import com.dailyforge.workout.repo.WorkoutSetRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The summary of a finished session (owner request): sets, volume, time, PRs, and the
 * same numbers for the last time this plan day was trained.
 *
 * <p>Volume is weight x reps over rep-counted strength sets only: a plank's seconds or a
 * carry's metres are not reps. Time runs from the first set logged to the later of the
 * last set and the moment the session finished, so it is time training, not time the
 * page was open. A PR is a set heavier than anything before today (more reps at the
 * same weight counts too); an exercise done for the first time has nothing to beat.
 */
@Service
public class SessionSummaryService {

    public record Numbers(LocalDate date, int sets, int exercises, BigDecimal volumeKg, Integer minutes) {}

    public record Summary(Numbers today, int skipped, List<String> prs, Numbers previous) {}

    private final WorkoutSetRepository sets;
    private final WorkoutSessionRepository sessions;
    private final WorkoutExerciseCompletionRepository completions;
    private final ExerciseRepository exercises;

    public SessionSummaryService(
            WorkoutSetRepository sets,
            WorkoutSessionRepository sessions,
            WorkoutExerciseCompletionRepository completions,
            ExerciseRepository exercises) {
        this.sets = sets;
        this.sessions = sessions;
        this.completions = completions;
        this.exercises = exercises;
    }

    /** Null until the session is complete. */
    @Transactional(readOnly = true)
    public Summary summary(WorkoutSession session) {
        if (!session.isCompleted()) {
            return null;
        }
        List<WorkoutSet> todays = sets.findAllBySessionIdAndDeletedAtIsNullOrderBySetNumberAsc(session.getId());
        int skipped = (int) completions.findAllBySessionId(session.getId()).stream().filter(WorkoutExerciseCompletion::isSkipped).count();

        Numbers previous = null;
        for (WorkoutSession earlier : sessions.findTop5ByUserIdAndPlanIdAndDayIndexAndOccurredOnBeforeOrderByOccurredOnDesc(
                session.getUserId(), session.getPlanId(), session.getDayIndex(), session.getOccurredOn())) {
            List<WorkoutSet> theirs = sets.findAllBySessionIdAndDeletedAtIsNullOrderBySetNumberAsc(earlier.getId());
            if (!theirs.isEmpty()) {
                previous = numbers(earlier, theirs);
                break;
            }
        }
        return new Summary(numbers(session, todays), skipped, prs(session, todays), previous);
    }

    private Numbers numbers(WorkoutSession session, List<WorkoutSet> list) {
        Map<UUID, Exercise> byId = new LinkedHashMap<>();
        BigDecimal volume = BigDecimal.ZERO;
        for (WorkoutSet set : list) {
            Exercise e = byId.computeIfAbsent(set.getExerciseId(), id -> exercises.findById(id).orElse(null));
            if (e != null && e.getKind() == ExerciseKind.STRENGTH && e.getMeasure() == ExerciseMeasure.REPS && set.getTotalWeightKg() != null) {
                volume = volume.add(set.getTotalWeightKg().multiply(BigDecimal.valueOf(set.getReps())));
            }
        }
        Integer minutes = null;
        if (!list.isEmpty()) {
            Instant first = list.stream().map(WorkoutSet::getLoggedAt).min(Comparator.naturalOrder()).orElseThrow();
            Instant last = list.stream().map(WorkoutSet::getLoggedAt).max(Comparator.naturalOrder()).orElseThrow();
            if (session.getCompletedAt() != null && session.getCompletedAt().isAfter(last)) {
                last = session.getCompletedAt();
            }
            minutes = (int) Math.max(1, Duration.between(first, last).toMinutes());
        }
        return new Numbers(session.getOccurredOn(), list.size(), byId.size(), volume.setScale(0, java.math.RoundingMode.HALF_UP), minutes);
    }

    private List<String> prs(WorkoutSession session, List<WorkoutSet> list) {
        Map<UUID, WorkoutSet> bestToday = new LinkedHashMap<>();
        Comparator<WorkoutSet> better = Comparator.comparing(WorkoutSet::getTotalWeightKg).thenComparingInt(WorkoutSet::getReps);
        for (WorkoutSet set : list) {
            bestToday.merge(set.getExerciseId(), set, (a, b) -> better.compare(a, b) >= 0 ? a : b);
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<UUID, WorkoutSet> e : bestToday.entrySet()) {
            var before = sets.findBestBefore(session.getUserId(), e.getKey(), session.getOccurredOn(), PageRequest.of(0, 1));
            if (!before.isEmpty() && better.compare(e.getValue(), before.get(0)) > 0) {
                exercises.findById(e.getKey()).ifPresent(x -> out.add(x.getName()));
            }
        }
        return out;
    }
}
