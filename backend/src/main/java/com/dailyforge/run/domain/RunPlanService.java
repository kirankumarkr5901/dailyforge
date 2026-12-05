package com.dailyforge.run.domain;

import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The 4+2 plan's two runs, week by week (owner request): Thursday makes you faster (tempo and
 * intervals on alternate weeks) and Saturday makes you last longer (the long easy run). An
 * 8-week build from about 17 to 21 km a week, never more than about 10% up, with a deload in
 * week 7. Shown while the user has the 4+2 plan; the runs themselves are logged in Runs as usual.
 */
@Service
public class RunPlanService {

    /** Matches the workout side's starter code and plan name. */
    static final String STARTER_CODE = "four-plus-two-2026-12";
    static final String PLAN_NAME = "4+2 training plan";

    record Week(String thursdayTitle, String thursdayDetail, String thursdayEffort, int longRunKm, int weekKm, boolean deload) {}

    private static final String TEMPO_EFFORT = "7/10: a few words, not sentences";
    private static final String INTERVAL_EFFORT = "8/10 on the hard parts";
    private static final String EASY_EFFORT = "3–4/10: full sentences";

    private static Week tempo(int minutes, int longKm, int weekKm) {
        return new Week("Tempo, " + minutes + " min",
                "10 min easy, " + minutes + " min comfortably hard, 10 min easy. In the park.", TEMPO_EFFORT, longKm, weekKm, false);
    }

    private static Week intervals(int reps, int longKm, int weekKm) {
        return new Week("Intervals, " + reps + " × 3 min",
                "10 min easy, " + reps + " × 3 min hard with 2 min easy jog between, 10 min easy. In the park.",
                INTERVAL_EFFORT, longKm, weekKm, false);
    }

    static final List<Week> BUILD = List.of(
            tempo(15, 10, 17),
            intervals(4, 10, 17),
            tempo(17, 11, 18),
            intervals(5, 11, 18),
            tempo(20, 12, 20),
            intervals(6, 12, 20),
            new Week("Deload: 6 km easy", "6 km at an easy, talking pace. Lets the build's fatigue clear.", EASY_EFFORT, 9, 15, true),
            tempo(20, 13, 21));

    public record Session(LocalDate date, String title, String detail, String effort, boolean done) {}

    public record Plan(
            /** 1-based week of the build; 0 before it starts. */
            int week,
            int weeks,
            LocalDate startsOn,
            LocalDate weekStart,
            int weekKm,
            boolean deload,
            /** Past week 8: the build is done and the last week's pattern is shown. */
            boolean finished,
            Session thursday,
            Session saturday) {}

    private final JdbcTemplate jdbc;
    private final RunService runs;
    private final DayService dayService;
    private final IdentityService identity;

    public RunPlanService(JdbcTemplate jdbc, RunService runs, DayService dayService, IdentityService identity) {
        this.jdbc = jdbc;
        this.runs = runs;
        this.dayService = dayService;
        this.identity = identity;
    }

    /** This week's two runs, or null when the user doesn't have the 4+2 plan. */
    @Transactional(readOnly = true)
    public Plan thisWeek(UUID userId) {
        Integer plans = jdbc.queryForObject(
                "SELECT COUNT(*) FROM workout_plan WHERE user_id = ? AND name = ? AND archived_at IS NULL",
                Integer.class, userId, PLAN_NAME);
        List<java.sql.Timestamp> given = jdbc.queryForList(
                "SELECT given_at FROM starter_plan_given WHERE user_id = ? AND code = ?",
                java.sql.Timestamp.class, userId, STARTER_CODE);
        if (plans == null || plans == 0 || given.isEmpty()) {
            return null;
        }
        ZoneId zone = dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
        LocalDate today = dayService.today(zone);
        LocalDate startsOn = firstMondayFrom(given.get(0).toInstant().atZone(zone).toLocalDate());
        return weekOf(startsOn, today, d -> !runs.list(userId, d, d).isEmpty());
    }

    /** The Monday on or after the day the plan was given: a plan given midweek starts next week. */
    static LocalDate firstMondayFrom(LocalDate day) {
        int back = day.getDayOfWeek().getValue() - 1;
        return back == 0 ? day : day.minusDays(back).plusWeeks(1);
    }

    static Plan weekOf(LocalDate startsOn, LocalDate today, java.util.function.Predicate<LocalDate> ranOn) {
        long weeksIn = today.isBefore(startsOn) ? -1 : ChronoUnit.WEEKS.between(startsOn, today);
        int index = (int) Math.max(0, Math.min(weeksIn, BUILD.size() - 1));
        Week w = BUILD.get(index);
        LocalDate weekStart = startsOn.plusWeeks(index);
        if (weeksIn > index) {
            // Past the build: the same days of this calendar week.
            weekStart = today.minusDays(today.getDayOfWeek().getValue() - 1L);
        }
        LocalDate thu = weekStart.plusDays(3);
        LocalDate sat = weekStart.plusDays(5);
        Session thursday = new Session(thu, w.thursdayTitle(), w.thursdayDetail(), w.thursdayEffort(), ranOn.test(thu));
        Session saturday = new Session(sat, "Long run, " + w.longRunKm() + " km easy",
                "Easy the whole way. Finish before about 9 am or start after 4:30 pm to dodge the heat; over 75 min, carry water.",
                EASY_EFFORT, ranOn.test(sat));
        return new Plan(weeksIn < 0 ? 0 : index + 1, BUILD.size(), startsOn, weekStart, w.weekKm(), w.deload(),
                weeksIn >= BUILD.size(), thursday, saturday);
    }
}
