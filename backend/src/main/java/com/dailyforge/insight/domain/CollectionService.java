package com.dailyforge.insight.domain;

import com.dailyforge.goal.domain.BenchmarkService;
import com.dailyforge.run.domain.Run;
import com.dailyforge.run.repo.RunRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The card collection on the Milestones page (points idea 21, owner decision
 * 2026-12-12). Four sets; a full set earns a title, a reward that isn't points. Like
 * badges, every card is worked out from data that already exists, never tracked on its
 * own, so a card can't disagree with the page it sits on.
 */
@Service
public class CollectionService {

    public record Card(String key, String label, boolean unlocked, LocalDate unlockedOn) {}

    public record CardSet(String key, String name, String title, boolean complete, List<Card> cards) {}

    static final int[] DISTANCE_KM = {10, 50, 100, 250, 500, 1000};
    static final int[] PR_EXERCISES = {5, 10, 25, 50};
    static final int[] STREAK_DAYS = {7, 30, 66, 100};

    private final BenchmarkService benchmarks;
    private final RunRepository runs;
    private final JdbcTemplate jdbc;

    public CollectionService(BenchmarkService benchmarks, RunRepository runs, JdbcTemplate jdbc) {
        this.benchmarks = benchmarks;
        this.runs = runs;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<CardSet> sets(UUID userId) {
        return List.of(benchmarkSet(userId), distanceSet(userId), prSet(userId), streakSet(userId));
    }

    /** The titles of every complete set, for showing beside the user's name. */
    @Transactional(readOnly = true)
    public List<String> titles(UUID userId) {
        return sets(userId).stream().filter(CardSet::complete).map(CardSet::title).toList();
    }

    private CardSet benchmarkSet(UUID userId) {
        Map<String, LocalDate> reached = new HashMap<>();
        benchmarks.awards(userId).stream()
                .filter(a -> a.kind().equals("target"))
                .forEach(a -> reached.merge(a.test().key(), a.on(), (x, y) -> x.isBefore(y) ? x : y));
        List<Card> cards = BenchmarkService.TESTS.stream()
                .map(t -> new Card("bench-" + t.key(), t.title(), reached.containsKey(t.key()), reached.get(t.key())))
                .toList();
        return set("benchmarks", "Benchmarks", "Benchmarked", cards);
    }

    private CardSet distanceSet(UUID userId) {
        List<Run> all = runs.findAllByUserIdAndDeletedAtIsNullOrderByOccurredOnAscCreatedAtAsc(userId);
        List<Card> cards = new ArrayList<>();
        for (int km : DISTANCE_KM) {
            long meters = 0;
            LocalDate on = null;
            for (Run run : all) {
                meters += run.getDistanceMeters();
                if (meters >= km * 1000L) {
                    on = run.getOccurredOn();
                    break;
                }
            }
            cards.add(new Card("km-" + km, String.format("%,d km run", km), on != null, on));
        }
        return set("distance", "Distance", "Road warrior", cards);
    }

    /** A new best on N different exercises: the day each exercise first earned a PR, in order. */
    private CardSet prSet(UUID userId) {
        List<LocalDate> firsts = jdbc.query(
                "SELECT MIN(pe.occurred_on) FROM points_entry pe JOIN workout_set ws ON ws.id = pe.source_id "
                        + "WHERE pe.user_id = ? AND pe.source_type = 'WORKOUT_SET' AND pe.rule_code = 'WORKOUT_PR' "
                        + "AND pe.amount > 0 AND pe.reversed = FALSE GROUP BY ws.exercise_id ORDER BY 1",
                (rs, i) -> rs.getDate(1).toLocalDate(),
                userId);
        List<Card> cards = new ArrayList<>();
        for (int n : PR_EXERCISES) {
            boolean unlocked = firsts.size() >= n;
            cards.add(new Card("pr-" + n, "Bests on " + n + " exercises", unlocked, unlocked ? firsts.get(n - 1) : null));
        }
        return set("prs", "Personal records", "Record breaker", cards);
    }

    private CardSet streakSet(UUID userId) {
        Integer best = jdbc.queryForObject(
                "SELECT COALESCE(MAX(s.best_streak), 0) FROM habit_streak s JOIN habit h ON h.id = s.habit_id WHERE h.user_id = ? AND h.times_per_week IS NULL",
                Integer.class, userId);
        int b = best == null ? 0 : best;
        List<Card> cards = new ArrayList<>();
        for (int days : STREAK_DAYS) {
            cards.add(new Card("streak-" + days, days + "-day habit streak", b >= days, null));
        }
        return set("streaks", "Streaks", "Unbreakable", cards);
    }

    private static CardSet set(String key, String name, String title, List<Card> cards) {
        return new CardSet(key, name, title, cards.stream().allMatch(Card::unlocked), cards);
    }
}
