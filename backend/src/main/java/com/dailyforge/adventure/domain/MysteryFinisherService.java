package com.dailyforge.adventure.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.habit.domain.ScheduleDays;
import com.dailyforge.points.domain.PointsResult;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Mystery workout (fun idea 17): on a gym day the Workouts page shows a sealed card. Open
 * it at the gym for a 5-10 minute finisher; mark it done for points. With no gym weekdays
 * picked, every day is a gym day.
 */
@Service
public class MysteryFinisherService {

    static final String SOURCE = "MYSTERY_FINISHER";

    public record Finisher(String key, String title, String how, int minutes) {}

    public static final List<Finisher> FINISHERS = List.of(
            new Finisher("BURPEE_LADDER", "Burpee ladder", "1 burpee, rest, 2 burpees, rest... up to 10. That's 55.", 8),
            new Finisher("FARMER_CARRY", "Farmer's carry", "4 rounds: walk 40 m with heavy dumbbells, rest 60 s.", 8),
            new Finisher("PLANK_TRIO", "Plank trio", "3 rounds: 40 s front plank, 30 s each side plank.", 7),
            new Finisher("EMOM_SWINGS", "Swing EMOM", "Every minute for 8 minutes: 15 kettlebell or dumbbell swings.", 8),
            new Finisher("PUSHUP_100", "Push-up century", "100 push-ups, as few sets as you can.", 8),
            new Finisher("WALL_SIT", "Wall sit ladder", "Wall sit 30 s, 45 s, 60 s, 45 s, 30 s. Rest 30 s between.", 6),
            new Finisher("ROW_500", "500 m row sprint", "Row 500 m as fast as you can. Note your time.", 5),
            new Finisher("STAIR_CLIMB", "Stair climber burner", "6 minutes: 30 s fast, 30 s easy.", 6),
            new Finisher("DEAD_HANG", "Dead hang total", "Hang from the bar for 3 minutes in total, as few sets as you can.", 6),
            new Finisher("GOBLET_100", "Goblet squat 100", "100 goblet squats with a moderate weight, in as few sets as you can.", 9),
            new Finisher("TABATA_BIKE", "Bike Tabata", "8 rounds: 20 s all-out on the bike, 10 s easy.", 4),
            new Finisher("LUNGE_WALK", "Walking lunges", "3 lengths of the gym with dumbbells, rest 45 s between.", 7),
            new Finisher("CORE_CIRCUIT", "Core circuit", "3 rounds: 15 dead bugs, 10 hollow rocks, 20 mountain climbers.", 8),
            new Finisher("SLED_PUSH", "Sled push", "6 pushes of 20 m. Rest as long as the push took.", 7),
            new Finisher("SKIP_1000", "1,000 skips", "1,000 rope skips in as few sets as you can.", 10),
            new Finisher("BAND_PUMP", "Shoulder pump", "3 rounds: 20 band pull-aparts, 15 face pulls, 10 Y-raises.", 7),
            new Finisher("TREADMILL_HILL", "Hill repeats", "5 x 1 minute at 10% incline, fast walk or jog; 1 minute flat.", 10),
            new Finisher("SUITCASE", "Suitcase carry", "3 rounds each side: 30 m with one heavy dumbbell. Stay tall.", 7),
            new Finisher("DROP_SET", "Last-exercise drop set", "One more set of your last exercise, then drop the weight 20% twice. No rest.", 5),
            new Finisher("BEAR_CRAWL", "Bear crawl", "4 rounds: 20 m forward, 20 m back. Knees off the floor.", 6));

    public record Card(LocalDate date, boolean gymDay, boolean opened, boolean done, Finisher finisher, int points) {}

    private final JdbcTemplate jdbc;
    private final AdventureSupport support;

    public MysteryFinisherService(JdbcTemplate jdbc, AdventureSupport support) {
        this.jdbc = jdbc;
        this.support = support;
    }

    /** Today's card; the finisher stays hidden until opened. */
    @Transactional
    public Card today(UUID userId) {
        LocalDate today = support.today(userId);
        int points = support.rulePoints("MYSTERY_FINISHER", userId);
        if (!gymDay(userId, today)) {
            return new Card(today, false, false, false, null, points);
        }
        Row row = row(userId, today);
        if (row == null) {
            String key = deal(userId, today);
            jdbc.update("INSERT INTO mystery_finisher (user_id, on_date, finisher_key) VALUES (?, ?, ?)", userId, Date.valueOf(today), key);
            row = new Row(key, false, false);
        }
        return new Card(today, true, row.opened(), row.done(), row.opened() ? finisher(row.key()) : null, points);
    }

    @Transactional
    public Card open(UUID userId) {
        Card card = today(userId);
        if (!card.gymDay()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "No mystery card today. It comes on gym days.");
        }
        jdbc.update("UPDATE mystery_finisher SET opened_at = ? WHERE user_id = ? AND on_date = ? AND opened_at IS NULL",
                Timestamp.from(Instant.now()), userId, Date.valueOf(card.date()));
        return today(userId);
    }

    @Transactional
    public PointsResult done(UUID userId) {
        Card card = today(userId);
        if (!card.opened()) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Open the card first.");
        }
        jdbc.update("UPDATE mystery_finisher SET done_at = ? WHERE user_id = ? AND on_date = ? AND done_at IS NULL",
                Timestamp.from(Instant.now()), userId, Date.valueOf(card.date()));
        return support.payOnce(userId, card.date(), "MYSTERY_FINISHER", SOURCE, null,
                "Mystery finisher: " + card.finisher().title(), "mystery:" + card.date());
    }

    private boolean gymDay(UUID userId, LocalDate day) {
        List<int[]> rows = jdbc.query("SELECT days FROM gym_schedule WHERE user_id = ?", (rs, i) -> new int[] {rs.getInt(1)}, userId);
        return rows.isEmpty() || rows.get(0)[0] == 0 || ScheduleDays.isScheduled(rows.get(0)[0], day);
    }

    /** Not one of the last 7 dealt, picked the same way on every look today. */
    private String deal(UUID userId, LocalDate day) {
        List<String> recent = jdbc.query(
                "SELECT finisher_key FROM mystery_finisher WHERE user_id = ? ORDER BY on_date DESC LIMIT 7",
                (rs, i) -> rs.getString(1), userId);
        List<Finisher> fresh = FINISHERS.stream().filter(f -> !recent.contains(f.key())).toList();
        Random random = new Random(userId.getMostSignificantBits() ^ day.toEpochDay());
        return fresh.get(random.nextInt(fresh.size())).key();
    }

    private static Finisher finisher(String key) {
        return FINISHERS.stream().filter(f -> f.key().equals(key)).findFirst().orElse(FINISHERS.get(0));
    }

    private record Row(String key, boolean opened, boolean done) {}

    private Row row(UUID userId, LocalDate day) {
        List<Row> rows = jdbc.query("SELECT finisher_key, opened_at, done_at FROM mystery_finisher WHERE user_id = ? AND on_date = ?",
                (rs, i) -> new Row(rs.getString(1), rs.getTimestamp(2) != null, rs.getTimestamp(3) != null), userId, Date.valueOf(day));
        return rows.isEmpty() ? null : rows.get(0);
    }
}
