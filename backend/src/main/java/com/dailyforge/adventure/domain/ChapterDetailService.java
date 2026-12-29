package com.dailyforge.adventure.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.habit.domain.Habit;
import com.dailyforge.habit.domain.HabitService;
import com.dailyforge.habit.domain.HabitStreakService;
import com.dailyforge.mobility.domain.MobilityCatalog;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What a finished chapter of The Forge Road took: the days, and what was logged on them. */
@Service
public class ChapterDetailService {

    public record Line(LocalDate date, String text) {}

    /** {@code days}: from the chapter's first day to its last, both counted. */
    public record Detail(int number, LocalDate from, LocalDate to, int days, String summary, List<Line> lines) {}

    private final JdbcTemplate jdbc;
    private final CampaignService campaign;
    private final HabitService habits;
    private final HabitStreakService streaks;

    public ChapterDetailService(JdbcTemplate jdbc, CampaignService campaign, HabitService habits, HabitStreakService streaks) {
        this.jdbc = jdbc;
        this.campaign = campaign;
        this.habits = habits;
        this.streaks = streaks;
    }

    @Transactional
    public Detail detail(UUID userId, int number) {
        var status = campaign.status(userId);
        var chapter = status.chapters().stream().filter(c -> c.number() == number && c.finishedOn() != null).findFirst()
                .orElseThrow(() -> ApiException.notFound("That finished chapter"));
        LocalDate to = chapter.finishedOn();
        LocalDate from = number == 1 ? status.startedOn() : status.chapters().get(number - 2).finishedOn().plusDays(1);
        // Chapters caught up on in one go can start after the day they were settled for.
        if (from.isAfter(to)) from = to;
        int days = (int) (to.toEpochDay() - from.toEpochDay() + 1);

        List<Line> lines = switch (chapter.objective()) {
            case WORKOUTS -> workouts(userId, from, to);
            case RUN_KM -> runs(userId, from, to);
            case HABIT_STREAK -> streak(userId, to, chapter.target());
            case MOBILITY -> mobility(userId, from, to);
            case JOURNAL_DAYS -> journal(userId, from, to);
        };
        String summary = switch (chapter.objective()) {
            case WORKOUTS -> count(lines.size(), "training day");
            case RUN_KM -> count(lines.size(), "run") + ", " + km(metres(userId, from, to));
            case HABIT_STREAK -> lines.isEmpty() ? chapter.goal() : count(lines.size(), "habit") + " on a long enough streak";
            case MOBILITY -> count(lines.size(), "mobility session");
            case JOURNAL_DAYS -> count(lines.size(), "journal page");
        };
        return new Detail(number, from, to, days, summary, lines);
    }

    /** "Bench press, Squat + 2 more, 14 sets". */
    private List<Line> workouts(UUID userId, LocalDate from, LocalDate to) {
        Map<LocalDate, List<String>> names = new LinkedHashMap<>();
        Map<LocalDate, Integer> sets = new LinkedHashMap<>();
        jdbc.query("SELECT sess.occurred_on, e.name, COUNT(*) FROM workout_set s JOIN workout_session sess ON sess.id = s.session_id "
                        + "JOIN exercise e ON e.id = s.exercise_id WHERE sess.user_id = ? AND s.deleted_at IS NULL "
                        + "AND sess.occurred_on BETWEEN ? AND ? GROUP BY sess.occurred_on, e.name "
                        + "ORDER BY sess.occurred_on, COUNT(*) DESC, e.name",
                rs -> {
                    LocalDate day = rs.getDate(1).toLocalDate();
                    names.computeIfAbsent(day, d -> new ArrayList<>()).add(rs.getString(2));
                    sets.merge(day, rs.getInt(3), Integer::sum);
                },
                userId, Date.valueOf(from), Date.valueOf(to));
        return names.entrySet().stream()
                .map(e -> {
                    List<String> n = e.getValue();
                    String shown = String.join(", ", n.subList(0, Math.min(2, n.size())));
                    String more = n.size() > 2 ? " + " + (n.size() - 2) + " more" : "";
                    return new Line(e.getKey(), shown + more + ", " + count(sets.get(e.getKey()), "set"));
                })
                .toList();
    }

    private List<Line> runs(UUID userId, LocalDate from, LocalDate to) {
        return jdbc.query("SELECT occurred_on, distance_meters FROM run WHERE user_id = ? AND deleted_at IS NULL "
                        + "AND occurred_on BETWEEN ? AND ? ORDER BY occurred_on, created_at",
                (rs, i) -> new Line(rs.getDate(1).toLocalDate(), km(rs.getLong(2))),
                userId, Date.valueOf(from), Date.valueOf(to));
    }

    private long metres(UUID userId, LocalDate from, LocalDate to) {
        Long m = jdbc.queryForObject("SELECT COALESCE(SUM(distance_meters), 0) FROM run WHERE user_id = ? AND deleted_at IS NULL "
                + "AND occurred_on BETWEEN ? AND ?", Long.class, userId, Date.valueOf(from), Date.valueOf(to));
        return m == null ? 0 : m;
    }

    /** The habits whose streak was long enough on the day the chapter was finished, longest first. */
    private List<Line> streak(UUID userId, LocalDate on, int target) {
        record Run(Habit habit, int length, LocalDate since) {}
        return habits.listAll(userId).stream()
                .filter(h -> !h.getActiveFrom().isAfter(on) && !h.isWeekly())
                .map(h -> {
                    var r = streaks.compute(h, h.getActiveFrom(), on);
                    int n = r.currentStreak();
                    return new Run(h, n, n == 0 ? on : r.doneDates().get(r.doneDates().size() - n));
                })
                .filter(r -> r.length() >= target)
                .sorted((a, b) -> b.length() - a.length())
                .map(r -> new Line(r.since(), r.habit().getName() + ", " + r.length() + "-day streak"))
                .toList();
    }

    private List<Line> mobility(UUID userId, LocalDate from, LocalDate to) {
        return jdbc.query("SELECT occurred_on, flow_code FROM mobility_log WHERE user_id = ? AND occurred_on BETWEEN ? AND ? "
                        + "ORDER BY occurred_on, created_at",
                (rs, i) -> {
                    String code = rs.getString(2);
                    String name = MobilityCatalog.FLOWS.stream().filter(f -> f.code().equals(code)).findFirst()
                            .map(MobilityCatalog.Flow::name).orElse("Mobility session");
                    return new Line(rs.getDate(1).toLocalDate(), name);
                },
                userId, Date.valueOf(from), Date.valueOf(to));
    }

    /** Only that a page was written: its words stay in the Journal. */
    private List<Line> journal(UUID userId, LocalDate from, LocalDate to) {
        return jdbc.query("SELECT entry_date FROM journal_entry WHERE user_id = ? AND first_written_on IS NOT NULL "
                        + "AND entry_date BETWEEN ? AND ? ORDER BY entry_date",
                (rs, i) -> new Line(rs.getDate(1).toLocalDate(), "Page written"),
                userId, Date.valueOf(from), Date.valueOf(to));
    }

    static String km(long metres) {
        double km = Math.round(metres / 100.0) / 10.0;
        return (km == Math.rint(km) ? String.valueOf((long) km) : String.valueOf(km)) + " km";
    }

    static String count(int n, String what) {
        return n + " " + what + (n == 1 ? "" : "s");
    }
}
