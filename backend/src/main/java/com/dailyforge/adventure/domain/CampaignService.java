package com.dailyforge.adventure.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.RolloverParticipant;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Campaign mode (fun idea 15): "The Forge Road", eight chapters over about twelve weeks.
 * Each chapter opens when a real objective is met, counted from the day the chapter
 * before it was finished. After chapter 8 a new season can start, a quarter harder.
 */
@Service
public class CampaignService implements RolloverParticipant {

    static final String SOURCE = "CAMPAIGN";

    public enum Objective { WORKOUTS, RUN_KM, HABIT_STREAK, MOBILITY, JOURNAL_DAYS }

    public record Chapter(int number, String title, String story, Objective objective, int target) {}

    public static final List<Chapter> CHAPTERS = List.of(
            new Chapter(1, "The cold forge", "The old forge at the edge of town has gone cold. Someone has to light it again.",
                    Objective.WORKOUTS, 3),
            new Chapter(2, "Gathering fuel", "A fire needs fuel. You head out on the roads to gather it, one kilometre at a time.",
                    Objective.RUN_KM, 10),
            new Chapter(3, "The first spark", "Sparks only catch when you strike the same spot, day after day.",
                    Objective.HABIT_STREAK, 7),
            new Chapter(4, "Working the bellows", "The fire is alive but weak. It needs steady breath, session after session.",
                    Objective.WORKOUTS, 6),
            new Chapter(5, "The long road", "The ore you need lies far away. The road is long, and you run it.",
                    Objective.RUN_KM, 25),
            new Chapter(6, "Tempering", "Hard metal that can't bend will break. Time to make it supple.",
                    Objective.MOBILITY, 4),
            new Chapter(7, "The smith's notes", "Every great smith keeps notes. You write down what the forge is teaching you.",
                    Objective.JOURNAL_DAYS, 7),
            new Chapter(8, "Forged", "One last trial at the anvil. When it's done, the blade is yours.",
                    Objective.WORKOUTS, 12));

    public record ChapterView(int number, String title, String story, Objective objective, int target, String goal,
                              double progress, LocalDate finishedOn, boolean current) {}

    public record Status(int season, LocalDate startedOn, LocalDate finishedOn, List<ChapterView> chapters, int chapterPoints) {}

    private final JdbcTemplate jdbc;
    private final AdventureMetrics metrics;
    private final AdventureSupport support;

    public CampaignService(JdbcTemplate jdbc, AdventureMetrics metrics, AdventureSupport support) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.support = support;
    }

    /** Targets grow by a quarter each season. */
    static int target(Chapter c, int season) {
        return (int) Math.ceil(c.target() * (1 + 0.25 * (season - 1)));
    }

    @Transactional
    public Status status(UUID userId) {
        LocalDate today = support.today(userId);
        Season s = season(userId, today);
        List<LocalDate> done = finished(s.id());
        List<ChapterView> views = new ArrayList<>();
        for (Chapter c : CHAPTERS) {
            int i = c.number() - 1;
            int target = target(c, s.number());
            LocalDate finishedOn = i < done.size() ? done.get(i) : null;
            boolean current = i == done.size() && s.finishedOn() == null;
            double progress = finishedOn != null ? target : current ? progress(userId, c, from(s, done), today) : 0;
            views.add(new ChapterView(c.number(), c.title(), finishedOn != null || current ? c.story() : null, c.objective(),
                    target, goal(c.objective(), target), Math.min(progress, target), finishedOn, current));
        }
        return new Status(s.number(), s.startedOn(), s.finishedOn(), views, support.rulePoints("CAMPAIGN_CHAPTER", userId));
    }

    /** Starts the next season once the current one is finished. */
    @Transactional
    public Status nextSeason(UUID userId) {
        LocalDate today = support.today(userId);
        Season s = season(userId, today);
        if (s.finishedOn() == null) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Finish this season's last chapter first.");
        }
        insertSeason(userId, s.number() + 1, today);
        return status(userId);
    }

    /** Finishes every chapter whose objective has been met, paying each once. */
    @Transactional
    public PointsResult settle(UUID userId, LocalDate today) {
        Season s = season(userId, today);
        List<PointsResult> paid = new ArrayList<>();
        List<LocalDate> done = finished(s.id());
        if (s.finishedOn() == null && done.size() < CHAPTERS.size()) {
            Chapter c = CHAPTERS.get(done.size());
            if (progress(userId, c, from(s, done), today) < target(c, s.number())) {
                return support.none(userId);
            }
            jdbc.update("INSERT INTO campaign_chapter (season_id, chapter, finished_on) VALUES (?, ?, ?)",
                    s.id(), c.number(), Date.valueOf(today));
            paid.add(support.payOnce(userId, today, "CAMPAIGN_CHAPTER", SOURCE, s.id(),
                    "Campaign: " + c.title(), "campaign:" + s.id() + ":" + c.number()));
            if (c.number() == CHAPTERS.size()) {
                jdbc.update("UPDATE campaign_season SET finished_on = ? WHERE id = ?", Date.valueOf(today), s.id());
            }
            // The next chapter counts from tomorrow, so one day's work never opens two chapters.
        }
        return AdventureSupport.combine(userId, paid, support);
    }

    @Override
    @Transactional
    public void onDayClosed(UUID userId, LocalDate closedDate) {
        Integer any = jdbc.queryForObject("SELECT COUNT(*) FROM campaign_season WHERE user_id = ?", Integer.class, userId);
        if (any != null && any > 0) {
            settle(userId, closedDate);
        }
    }

    double progress(UUID userId, Chapter c, LocalDate from, LocalDate today) {
        return switch (c.objective()) {
            case WORKOUTS -> metrics.workoutDays(userId, from, today);
            case RUN_KM -> Math.floor(metrics.runKm(userId, from, today) * 10) / 10.0;
            case HABIT_STREAK -> metrics.longestCurrentHabitStreak(userId);
            case MOBILITY -> metrics.mobilitySessions(userId, from, today);
            case JOURNAL_DAYS -> metrics.journalDays(userId, from, today);
        };
    }

    static String goal(Objective o, int target) {
        return switch (o) {
            case WORKOUTS -> "Train on " + target + " days";
            case RUN_KM -> "Run " + target + " km";
            case HABIT_STREAK -> "Reach a " + target + "-day habit streak";
            case MOBILITY -> "Do " + target + " mobility sessions";
            case JOURNAL_DAYS -> "Write in your journal on " + target + " days";
        };
    }

    private record Season(UUID id, int number, LocalDate startedOn, LocalDate finishedOn) {}

    /** The chapter in progress counts from the day after the last one finished. */
    private static LocalDate from(Season s, List<LocalDate> done) {
        return done.isEmpty() ? s.startedOn() : done.get(done.size() - 1).plusDays(1);
    }

    private Season season(UUID userId, LocalDate today) {
        List<Season> rows = jdbc.query(
                "SELECT id, season, started_on, finished_on FROM campaign_season WHERE user_id = ? ORDER BY season DESC LIMIT 1",
                (rs, i) -> {
                    Date f = rs.getDate(4);
                    return new Season(rs.getObject(1, UUID.class), rs.getInt(2), rs.getDate(3).toLocalDate(),
                            f == null ? null : f.toLocalDate());
                },
                userId);
        if (!rows.isEmpty()) {
            return rows.get(0);
        }
        return insertSeason(userId, 1, today);
    }

    private Season insertSeason(UUID userId, int number, LocalDate startedOn) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO campaign_season (id, user_id, season, started_on, created_at) VALUES (?, ?, ?, ?, ?)",
                id, userId, number, Date.valueOf(startedOn), Timestamp.from(Instant.now()));
        return new Season(id, number, startedOn, null);
    }

    private List<LocalDate> finished(UUID seasonId) {
        return jdbc.query("SELECT finished_on FROM campaign_chapter WHERE season_id = ? ORDER BY chapter",
                (rs, i) -> rs.getDate(1).toLocalDate(), seasonId);
    }
}
