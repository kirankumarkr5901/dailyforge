package com.dailyforge.nutrition.domain;

import com.dailyforge.body.domain.EnergyService;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Diet breaks (owner request). How long you've been cutting is read from logged food:
 * weeks in a row whose average eaten calories sat clearly below your burn. After
 * {@link #SUGGEST_AFTER_WEEKS} of them the app suggests two weeks at maintenance; one
 * tap starts it, and it ends by itself. The saved budget never changes: a day a break
 * covers is simply judged against the maintenance figure (see {@link DietBreakBudget}).
 */
@Service
public class DietBreakService {

    public static final int SUGGEST_AFTER_WEEKS = 10;
    public static final int BREAK_DAYS = 14;
    /** A week counts as cutting when it averaged at least this far below the burn. */
    public static final int DEFICIT_KCAL = 200;
    /** A week needs this many logged days to count either way. */
    public static final int MIN_LOGGED_DAYS = 4;
    /** Mirrors EnergyService: a day under this is taken as not fully logged. */
    public static final int MIN_DAY_KCAL = 1000;
    static final int LOOKBACK_WEEKS = 26;
    static final int SNOOZE_DAYS = 14;

    public record Status(
            /** The break covering today, or null. */
            DietBreakBudget.Break active,
            /** Weeks in a row of eating below your burn, up to last week. */
            int cutWeeks,
            /** Show the suggestion: long enough cutting, no break running, not snoozed. */
            boolean suggest,
            /** Your burn now, what a break would set; null until there's a weight. */
            Integer maintenanceKcal) {}

    private final JdbcTemplate jdbc;
    private final EnergyService energy;
    private final DayService days;
    private final IdentityService identity;
    private final DietBreakBudget budget;

    public DietBreakService(
            JdbcTemplate jdbc, EnergyService energy, DayService days, IdentityService identity, DietBreakBudget budget) {
        this.budget = budget;
        this.jdbc = jdbc;
        this.energy = energy;
        this.days = days;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        LocalDate today = today(userId);
        DietBreakBudget.Break active = budget.breakOn(userId, today).orElse(null);
        EnergyService.Energy e = energy.estimate(userId);
        Integer maintenance = e == null ? null : roundKcal(e.tdeeKcal());
        if (maintenance == null) {
            return new Status(active, 0, false, null);
        }
        LocalDate thisMonday = mondayOf(today);
        LocalDate from = thisMonday.minusWeeks(LOOKBACK_WEEKS);
        Map<LocalDate, Integer> intake = new TreeMap<>();
        jdbc.query("SELECT occurred_on, SUM(kcal) FROM protein_log WHERE user_id = ? AND occurred_on >= ? AND occurred_on < ? "
                        + "GROUP BY occurred_on",
                rs -> {
                    intake.put(rs.getDate(1).toLocalDate(), rs.getInt(2));
                }, userId, from, thisMonday);
        LocalDate lastBreakEnd = jdbc.query(
                        "SELECT MAX(ends_on) FROM diet_break WHERE user_id = ? AND starts_on <= ?",
                        (rs, i) -> rs.getDate(1) == null ? null : rs.getDate(1).toLocalDate(), userId, today)
                .stream().findFirst().orElse(null);
        int weeks = cutWeeks(intake, maintenance, thisMonday, lastBreakEnd);
        LocalDate snoozedUntil = jdbc.query("SELECT snoozed_until FROM diet_break_snooze WHERE user_id = ?",
                        (rs, i) -> rs.getDate(1).toLocalDate(), userId)
                .stream().findFirst().orElse(null);
        boolean snoozed = snoozedUntil != null && !today.isAfter(snoozedUntil);
        boolean suggest = active == null && !snoozed && weeks >= SUGGEST_AFTER_WEEKS;
        return new Status(active, weeks, suggest, maintenance);
    }

    /**
     * Counted back from last week: a week averaging at least {@link #DEFICIT_KCAL} below
     * {@code burn} adds one; a week near or above it ends the run; a week with too few
     * logged days is skipped. A diet break ends it too: weeks before the last break
     * don't count.
     */
    static int cutWeeks(Map<LocalDate, Integer> intakeByDay, int burn, LocalDate thisMonday, LocalDate lastBreakEnd) {
        int weeks = 0;
        for (int i = 1; i <= LOOKBACK_WEEKS; i++) {
            LocalDate start = thisMonday.minusWeeks(i);
            if (lastBreakEnd != null && !start.isAfter(lastBreakEnd)) {
                break;
            }
            List<Integer> logged = intakeByDay.entrySet().stream()
                    .filter(en -> !en.getKey().isBefore(start) && en.getKey().isBefore(start.plusDays(7)))
                    .map(Map.Entry::getValue)
                    .filter(k -> k >= MIN_DAY_KCAL)
                    .toList();
            if (logged.size() < MIN_LOGGED_DAYS) {
                continue;
            }
            double avg = logged.stream().mapToInt(Integer::intValue).average().orElse(0);
            if (avg <= burn - DEFICIT_KCAL) {
                weeks++;
            } else {
                break;
            }
        }
        return weeks;
    }

    /** Two weeks at maintenance from today. Starting one while one runs changes nothing. */
    @Transactional
    public Status start(UUID userId) {
        LocalDate today = today(userId);
        if (budget.breakOn(userId, today).isEmpty()) {
            EnergyService.Energy e = energy.estimate(userId);
            if (e == null) {
                throw new com.dailyforge.common.error.ApiException(
                        com.dailyforge.common.error.ErrorCode.VALIDATION_FAILED,
                        org.springframework.http.HttpStatus.BAD_REQUEST,
                        "Log your weight first, so the app knows your maintenance calories.");
            }
            jdbc.update(
                    "INSERT INTO diet_break (id, user_id, starts_on, ends_on, maintenance_kcal, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID(), userId, today, today.plusDays(BREAK_DAYS - 1L), roundKcal(e.tdeeKcal()),
                    Timestamp.from(Instant.now()));
        }
        return status(userId);
    }

    /** Back to the cut from tomorrow; today stays at maintenance, since it may already be eaten. */
    @Transactional
    public Status end(UUID userId) {
        LocalDate today = today(userId);
        budget.breakOn(userId, today).ifPresent(b -> jdbc.update(
                "UPDATE diet_break SET ends_on = ? WHERE user_id = ? AND starts_on = ?", today, userId, b.startsOn()));
        return status(userId);
    }

    /** "Not now": hidden for two weeks. */
    @Transactional
    public Status snooze(UUID userId) {
        LocalDate until = today(userId).plusDays(SNOOZE_DAYS);
        jdbc.update("DELETE FROM diet_break_snooze WHERE user_id = ?", userId);
        jdbc.update("INSERT INTO diet_break_snooze (user_id, snoozed_until) VALUES (?, ?)", userId, until);
        return status(userId);
    }

    private LocalDate today(UUID userId) {
        return days.today(days.zoneOf(identity.requireSettings(userId).getTimeZone()));
    }

    static LocalDate mondayOf(LocalDate date) {
        return date.minusDays(date.getDayOfWeek().getValue() - 1L);
    }

    /** Nearest 10, within the budget's own limits. */
    static int roundKcal(int kcal) {
        return (int) Math.max(800, Math.min(6000, Math.round(kcal / 10.0) * 10));
    }
}
