package com.dailyforge.push.domain;

import com.dailyforge.play.domain.CoachLines;

import com.dailyforge.challenge.domain.ChallengeService;
import com.dailyforge.common.time.DayService;
import com.dailyforge.habit.domain.HabitBoardService;
import com.dailyforge.habit.domain.HabitDayState;
import com.dailyforge.nutrition.domain.ProteinService;
import com.dailyforge.nutrition.repo.NutritionSettingsRepository;
import java.sql.Date;
import java.sql.Time;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One daily nudge at the user's chosen time, only if something is still open:
 * "Still to do: Plank (day 12), Read, Stretch, 60 g protein".
 *
 * <p>Built around a metered database. Who wants a reminder, and when, is held in memory
 * and refreshed hourly (the rollover job already wakes the database then); the minute
 * tick compares clocks in memory and touches the database only when a reminder is
 * actually due. A reminder missed while the server slept is still sent within three
 * hours of its time, and dropped after that rather than arriving at a strange hour.
 */
@Service
public class DailyReminderService {

    private static final Logger log = LoggerFactory.getLogger(DailyReminderService.class);
    private static final Duration GRACE = Duration.ofHours(3);

    private final JdbcTemplate jdbc;
    private final PushSender sender;
    private final HabitBoardService habitBoard;
    private final ChallengeService challenges;
    private final ProteinService protein;
    private final NutritionSettingsRepository nutritionSettings;
    private final DayService dayService;
    private final Clock clock;
    private final com.dailyforge.identity.domain.IdentityService identity;
    private final com.dailyforge.insight.domain.WeeklyCoachService weeklyCoach;
    private final com.dailyforge.goal.domain.GoalService goals;
    private final com.dailyforge.journal.domain.LetterService letters;
    private final com.dailyforge.photo.domain.PhotoService photos;
    private final com.dailyforge.journal.domain.JournalGuideService journalGuide;
    private final com.dailyforge.reward.domain.WantService wants;

    private record Due(ZoneId zone, LocalTime time) {}

    private final Map<UUID, Due> schedule = new ConcurrentHashMap<>();
    /** Users already handled for a given local date, so the tick stays off the database. */
    private final Map<UUID, LocalDate> handled = new ConcurrentHashMap<>();

    public DailyReminderService(
            JdbcTemplate jdbc,
            PushSender sender,
            HabitBoardService habitBoard,
            ChallengeService challenges,
            ProteinService protein,
            NutritionSettingsRepository nutritionSettings,
            DayService dayService,
            Clock clock,
            com.dailyforge.identity.domain.IdentityService identity,
            com.dailyforge.insight.domain.WeeklyCoachService weeklyCoach,
            com.dailyforge.goal.domain.GoalService goals,
            com.dailyforge.journal.domain.LetterService letters,
            com.dailyforge.photo.domain.PhotoService photos,
            com.dailyforge.journal.domain.JournalGuideService journalGuide,
            com.dailyforge.reward.domain.WantService wants) {
        this.wants = wants;
        this.journalGuide = journalGuide;
        this.letters = letters;
        this.photos = photos;
        this.jdbc = jdbc;
        this.sender = sender;
        this.habitBoard = habitBoard;
        this.challenges = challenges;
        this.protein = protein;
        this.nutritionSettings = nutritionSettings;
        this.dayService = dayService;
        this.clock = clock;
        this.identity = identity;
        this.weeklyCoach = weeklyCoach;
        this.goals = goals;
    }

    // ------------------------------------------------------------------ settings

    public LocalTime reminderTime(UUID userId) {
        List<Time> times = jdbc.queryForList("SELECT reminder_time FROM user_settings WHERE user_id = ?", Time.class, userId);
        return times.isEmpty() || times.get(0) == null ? null : times.get(0).toLocalTime();
    }

    /** Sets or clears (null) the time, and updates the in-memory schedule straight away. */
    public void setReminderTime(UUID userId, LocalTime time) {
        jdbc.update("UPDATE user_settings SET reminder_time = ? WHERE user_id = ?", time == null ? null : Time.valueOf(time), userId);
        refresh(userId);
    }

    // ------------------------------------------------------------------ schedule

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 7 * * * *")
    public void refreshAll() {
        if (!sender.enabled()) {
            schedule.clear();
            return;
        }
        Map<UUID, Due> fresh = new ConcurrentHashMap<>();
        jdbc.query(
                "SELECT us.user_id, us.time_zone, us.reminder_time FROM user_settings us WHERE us.reminder_time IS NOT NULL "
                        + "AND EXISTS (SELECT 1 FROM push_subscription ps WHERE ps.user_id = us.user_id)",
                rs -> {
                    fresh.put(
                            rs.getObject(1, UUID.class),
                            new Due(dayService.zoneOf(rs.getString(2)), rs.getTime(3).toLocalTime()));
                });
        schedule.keySet().retainAll(fresh.keySet());
        schedule.putAll(fresh);
    }

    /** One user's entry, after they subscribe, unsubscribe or change the time. */
    public void refresh(UUID userId) {
        schedule.remove(userId);
        if (!sender.enabled()) {
            return;
        }
        jdbc.query(
                "SELECT us.time_zone, us.reminder_time FROM user_settings us WHERE us.user_id = ? AND us.reminder_time IS NOT NULL "
                        + "AND EXISTS (SELECT 1 FROM push_subscription ps WHERE ps.user_id = us.user_id)",
                rs -> {
                    schedule.put(userId, new Due(dayService.zoneOf(rs.getString(1)), rs.getTime(2).toLocalTime()));
                },
                userId);
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void tick() {
        for (Map.Entry<UUID, Due> e : schedule.entrySet()) {
            UUID userId = e.getKey();
            ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(e.getValue().zone());
            LocalDate today = now.toLocalDate();
            ZonedDateTime due = today.atTime(e.getValue().time()).atZone(e.getValue().zone());
            if (now.isBefore(due) || today.equals(handled.get(userId))) {
                continue;
            }
            handled.put(userId, today);
            if (now.isAfter(due.plus(GRACE))) {
                continue; // too late to be useful; tomorrow's will go out on time
            }
            try {
                sendIfOpen(userId, today);
            } catch (Exception ex) {
                log.warn("Daily reminder for {} failed: {}", userId, ex.toString());
            }
            try {
                sendWeeklyReview(userId, today);
            } catch (Exception ex) {
                log.warn("Weekly review for {} failed: {}", userId, ex.toString());
            }
            try {
                sendGoalNudges(userId, today);
            } catch (Exception ex) {
                log.warn("Goal nudge for {} failed: {}", userId, ex.toString());
            }
            try {
                sendLetters(userId, today);
            } catch (Exception ex) {
                log.warn("Letter push for {} failed: {}", userId, ex.toString());
            }
            try {
                sendPhotoReminder(userId, today);
            } catch (Exception ex) {
                log.warn("Photo reminder for {} failed: {}", userId, ex.toString());
            }
            try {
                sendJournalQuestion(userId, today);
            } catch (Exception ex) {
                log.warn("Journal push for {} failed: {}", userId, ex.toString());
            }
            try {
                sendWants(userId, today);
            } catch (Exception ex) {
                log.warn("Want list push for {} failed: {}", userId, ex.toString());
            }
        }
    }

    /** Claims the day (so a restart never sends twice), then sends only if something is open. */
    @Transactional
    public boolean sendIfOpen(UUID userId, LocalDate today) {
        // ON CONFLICT, not a caught error: on PostgreSQL a failed INSERT aborts the transaction.
        if (jdbc.update("INSERT INTO reminder_sent (user_id, sent_on) VALUES (?, ?) ON CONFLICT DO NOTHING",
                userId, Date.valueOf(today)) == 0) {
            return false;
        }
        String body = openItems(userId, today);
        if (missedGymDay(userId, today.minusDays(1))) {
            String missed = CoachLines.missedDay(CoachLines.voice(identity.requireSettings(userId).getCoachVoice()));
            body = body == null ? missed : missed + " " + body;
        }
        if (body == null) {
            return false;
        }
        return sender.send(userId, new PushSender.Message("DailyForge", body, "dailyforge-daily-reminder", "/home"), 3600) > 0;
    }

    /** Fun idea F10: a picked gym day that closed with no workout (its penalty is in the ledger). */
    boolean missedGymDay(UUID userId, LocalDate day) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM points_entry WHERE user_id = ? AND rule_code = 'GYM_MISSED' AND occurred_on = ? AND reversed = FALSE",
                Integer.class, userId, Date.valueOf(day));
        return n != null && n > 0;
    }

    /** On Sundays, at the reminder time: the AI coach's review of the week, once. */
    public boolean sendWeeklyReview(UUID userId, LocalDate today) {
        var review = weeklyCoach.forSundayPush(userId, today);
        if (review == null) {
            return false;
        }
        String body = review.summary().length() > 160 ? review.summary().substring(0, 157) + "..." : review.summary();
        return sender.send(userId, new PushSender.Message("Your week", body, "dailyforge-weekly-review", "/home"), 6 * 3600) > 0;
    }

    /**
     * Guided journal: while tonight's page is unwritten, the reminder asks its first question
     * ("Push day done, 18 sets. How did it feel?"); tapping it opens tonight's page.
     */
    public boolean sendJournalQuestion(UUID userId, LocalDate today) {
        String question = journalGuide.firstQuestion(userId, today);
        if (question == null) {
            return false;
        }
        return sender.send(userId,
                new PushSender.Message("Tonight's page", question, "dailyforge-journal", "/journal?tonight=1"), 6 * 3600) > 0;
    }

    /** The want list: "Do you still want Running shoes (₹4,000)?", once, when an item's wait is over. */
    public boolean sendWants(UUID userId, LocalDate today) {
        var due = wants.claimDue(userId, today);
        if (due.isEmpty()) {
            return false;
        }
        String body = due.size() == 1
                ? String.format(java.util.Locale.ENGLISH, "Do you still want %s (₹%,d)?", due.get(0).name(), due.get(0).price())
                : due.size() + " things on your want list are ready for a decision.";
        return sender.send(userId, new PushSender.Message("Want list", body, "dailyforge-wants", "/rewards?wants=1"), 12 * 3600) > 0;
    }

    /** Fun idea 7: "A letter from your past self is ready", once, on the day it opens. */
    public boolean sendLetters(UUID userId, LocalDate today) {
        int due = letters.claimDue(userId, today);
        if (due == 0) {
            return false;
        }
        String body = due == 1 ? "A letter from your past self is ready to open." : due + " letters from your past self are ready to open.";
        return sender.send(userId, new PushSender.Message("Letter to future you", body, "dailyforge-letter", "/journal"), 12 * 3600) > 0;
    }

    /**
     * Fun idea 9: on the 1st of the month, a nudge to take this month's progress photo, for
     * anyone who has taken one before. Claimed per month, so it goes once.
     */
    @Transactional
    public boolean sendPhotoReminder(UUID userId, LocalDate today) {
        if (today.getDayOfMonth() != 1 || !photos.enabled()) {
            return false;
        }
        Integer taken = jdbc.queryForObject("SELECT COUNT(*) FROM progress_photo WHERE user_id = ?", Integer.class, userId);
        if (taken == null || taken == 0) {
            return false;
        }
        if (jdbc.update("INSERT INTO photo_reminder_sent (user_id, month_start) VALUES (?, ?) ON CONFLICT DO NOTHING",
                userId, Date.valueOf(today)) == 0) {
            return false;
        }
        return sender.send(userId, new PushSender.Message("Progress photo",
                "New month: time for this month's photo, same spot and angle as last time.", "dailyforge-photo", "/body"), 12 * 3600) > 0;
    }

    /** Once per goal: "Run 30 km: 3 days left, 12 km to go", for each goal ending soon and still short. */
    public int sendGoalNudges(UUID userId, LocalDate today) {
        if (!identity.requireSettings(userId).isFeatureEnabled("GOALS")) {
            return 0;
        }
        int sent = 0;
        for (var goal : goals.claimEndingSoon(userId, today)) {
            String body = goalNudge(goal, today);
            sent += sender.send(userId, new PushSender.Message("Goal ending soon", body, "dailyforge-goal-" + goal.getId(), "/goals"), 6 * 3600) > 0 ? 1 : 0;
        }
        return sent;
    }

    static String goalNudge(com.dailyforge.goal.domain.Goal goal, LocalDate today) {
        int left = goal.daysLeft(today);
        String when = left == 1 ? "last day" : left + " days left";
        String togo = toGo(goal);
        return goal.getTitle() + ": " + when + (togo == null ? "" : ", " + togo);
    }

    /** "12 km to go", "3 more days", "1.5 kg to lose"; null when there is no number to show. */
    static String toGo(com.dailyforge.goal.domain.Goal goal) {
        if (goal.getTargetValue() == null) {
            return null;
        }
        java.math.BigDecimal gap = goal.getTargetValue().subtract(goal.getCurrentValue());
        if (goal.lowering()) {
            gap = goal.getCurrentValue().subtract(goal.getTargetValue());
        }
        String n = gap.abs().setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        return switch (goal.getKind()) {
            case RUN_DISTANCE -> n + " km to go";
            case BODY_METRIC -> n + " kg to " + (goal.lowering() ? "lose" : "gain");
            case EXERCISE_TARGET -> n + " kg more to lift";
            case HABIT_ADHERENCE -> n + " more streak days";
            case STEP_DAYS, NUTRITION_DAYS, WORKOUT_DAYS -> n + (n.equals("1") ? " more day" : " more days");
            case CUSTOM -> n + (goal.getUnit() != null ? " " + goal.getUnit() : "") + " to go";
        };
    }

    /** Up to three habit names; past that, the first two and "N more habits". */
    static List<String> namedHabits(List<String> names) {
        if (names.size() <= 3) {
            return names;
        }
        int more = names.size() - 2;
        return List.of(names.get(0), names.get(1), more + " more habits");
    }

    /** "Still to do: Plank (day 12), Read, Stretch, 60 g protein", or null when nothing is open. */
    public String openItems(UUID userId, LocalDate today) {
        List<String> parts = new ArrayList<>();

        var running = challenges.list(userId).stream()
                .filter(c -> c.status() == ChallengeService.Status.ACTIVE && !c.doneToday() && !c.restToday())
                .toList();
        Set<UUID> challengeHabits = running.stream().map(ChallengeService.View::habitId).collect(Collectors.toSet());
        running.forEach(c -> parts.add(c.title() + " (day " + c.dayNumber() + ")"));

        // Named, not counted (Habits idea 7): "Read, Stretch" says what to do; "2 habits"
        // only says that something is left. Past three names the rest are counted.
        List<String> habitsOpen = habitBoard.board(userId, today).habits().stream()
                .filter(h -> h.state() == HabitDayState.PENDING && !challengeHabits.contains(h.id()))
                .map(h -> h.name())
                .toList();
        parts.addAll(namedHabits(habitsOpen));

        if (identity.requireSettings(userId).isFeatureEnabled("NUTRITION") && nutritionSettings.existsById(userId)) {
            var day = protein.day(userId, today);
            int left = (int) Math.ceil(day.targetG() - day.totalG());
            if (left > 0) {
                parts.add(left + " g protein");
            }
            int waterLeft = day.waterTargetMl() - day.waterMl();
            if (waterLeft > 0) {
                // Up to two decimals, no trailing zeros: 1.75 L, 0.5 L, 2 L.
                parts.add(java.math.BigDecimal.valueOf(waterLeft)
                        .movePointLeft(3)
                        .setScale(2, java.math.RoundingMode.HALF_UP)
                        .stripTrailingZeros()
                        .toPlainString() + " L water");
            }
        }
        return parts.isEmpty() ? null
                : CoachLines.stillToDo(CoachLines.voice(identity.requireSettings(userId).getCoachVoice()), String.join(", ", parts));
    }
}
