package com.dailyforge.nutrition.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.RuleConfig;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Treat meals (owner design 2026-12-19). A day counts when it earned both the protein
 * target and the calorie budget points. Ten such days out of fourteen earn a treat meal,
 * usable within 7 days: using it costs points and gives that day extra calories (see
 * {@link DietBreakBudget}). It can be postponed once, to the next 7 days, where it
 * unlocks only after 5 of those days count. Silent: no pushes.
 */
@Service
public class TreatMealService {

    public static final String RULE = "TREAT_MEAL";
    static final int EARN_DAYS = 10;
    static final int EARN_WINDOW = 14;
    static final int USE_DAYS = 7;
    static final int POSTPONED_DAYS = 5;

    public enum State { NONE, READY, WAITING, USED_TODAY }

    public record Status(
            State state,
            /** Last day it can be used (READY), or the postponed week's last day (WAITING). */
            LocalDate useBy,
            boolean canPostpone,
            /** WAITING: counted days so far in the postponed week, of 5. */
            int postponedHits,
            /** NONE: counted days in the last 14, of 10. */
            int recentHits,
            int price,
            int extraKcal,
            boolean enabled) {}

    private record Treat(UUID id, LocalDate earnedOn, LocalDate useFrom, LocalDate useBy, boolean postponed,
            LocalDate usedOn, Integer cost) {}

    private final JdbcTemplate jdbc;
    private final PointsService points;
    private final PointsRuleConfigService rules;
    private final IdentityService identity;

    public TreatMealService(JdbcTemplate jdbc, PointsService points, PointsRuleConfigService rules, IdentityService identity) {
        this.jdbc = jdbc;
        this.points = points;
        this.rules = rules;
        this.identity = identity;
    }

    @Transactional
    public Status status(UUID userId) {
        LocalDate today = identity.today(userId);
        RuleConfig rule = rules.get(RULE, userId);
        Treat treat = current(userId, today);
        if (treat != null && today.equals(treat.usedOn())) {
            return status(rule, State.USED_TODAY, treat.useBy(), false, 0, 0);
        }
        if (treat != null && treat.usedOn() == null) {
            if (!treat.postponed()) {
                return status(rule, State.READY, treat.useBy(), true, 0, 0);
            }
            int hits = hits(userId, treat.useFrom(), min(today.minusDays(1), treat.useBy())).size();
            return status(rule, hits >= POSTPONED_DAYS ? State.READY : State.WAITING, treat.useBy(), false, hits, 0);
        }
        return status(rule, State.NONE, null, false, 0,
                hits(userId, today.minusDays(EARN_WINDOW), today.minusDays(1)).size());
    }

    /** Uses the treat meal today: the price comes off and today's budget grows. */
    @Transactional
    public PointsResult use(UUID userId) {
        LocalDate today = identity.today(userId);
        RuleConfig rule = rules.get(RULE, userId);
        Status status = status(userId);
        if (!rule.enabled() || status.state() != State.READY) {
            throw conflict("There's no treat meal to use today.");
        }
        int price = rule.getInt("points");
        int balance = points.snapshot(userId, identity.zoneOf(userId)).total();
        if (balance < price) {
            throw new ApiException(ErrorCode.OUT_OF_RANGE, HttpStatus.UNPROCESSABLE_CONTENT,
                    "A treat meal costs " + price + ". You have " + balance + ".");
        }
        Treat treat = current(userId, today);
        jdbc.update("UPDATE treat_meal SET used_on = ?, cost = ?, extra_kcal = ? WHERE id = ?",
                Date.valueOf(today), price, rule.getInt("extraKcal"), treat.id());
        return points.award(new AwardCommand(userId, today, PointsCategory.REWARD, "TREAT_MEAL_USE", -price,
                RULE, treat.id(), "Treat meal", "treat-meal:" + treat.id() + ":" + UUID.randomUUID()));
    }

    /** Takes back today's treat meal: the points return and the budget is as before. */
    @Transactional
    public PointsResult undo(UUID userId) {
        LocalDate today = identity.today(userId);
        Treat treat = current(userId, today);
        if (treat == null || !today.equals(treat.usedOn())) {
            throw conflict("Only today's treat meal can be undone.");
        }
        jdbc.update("UPDATE treat_meal SET used_on = NULL, cost = NULL, extra_kcal = NULL WHERE id = ?", treat.id());
        int refund = treat.cost() == null ? 0 : treat.cost();
        return refund == 0 ? points.nothing(userId) : points.award(new AwardCommand(userId, today,
                PointsCategory.REWARD, "TREAT_MEAL_UNDO", refund, RULE, treat.id(), "Treat meal undone",
                "treat-meal-undo:" + treat.id() + ":" + UUID.randomUUID()));
    }

    /** Once per treat: it moves to the next 7 days, where 5 counted days unlock it. */
    @Transactional
    public Status postpone(UUID userId) {
        LocalDate today = identity.today(userId);
        Status status = status(userId);
        if (!status.canPostpone()) {
            throw conflict("This treat meal can't be postponed.");
        }
        Treat treat = current(userId, today);
        jdbc.update("UPDATE treat_meal SET postponed = TRUE, use_from = ?, use_by = ? WHERE id = ?",
                Date.valueOf(today.plusDays(1)), Date.valueOf(today.plusDays(USE_DAYS)), treat.id());
        return status(userId);
    }

    /**
     * The treat that's still open or was used today, recording any newly earned one;
     * null when there's none. A treat past its last day, or a postponed one that can no
     * longer reach 5 days, is closed and the search for the next one starts after it.
     */
    private Treat current(UUID userId, LocalDate today) {
        Treat last = latest(userId);
        if (last != null && today.equals(last.usedOn())) {
            return last;
        }
        if (last != null && last.usedOn() == null && open(userId, last, today)) {
            return last;
        }
        // Fresh days only: none from before the last treat closed.
        LocalDate fresh = last == null
                ? today.minusDays(EARN_WINDOW)
                : (last.usedOn() != null ? last.usedOn() : last.useBy()).plusDays(1);
        fresh = max(fresh, today.minusDays(60));
        Set<LocalDate> hits = new HashSet<>(hits(userId, fresh, today.minusDays(1)));
        for (LocalDate d = fresh.plusDays(EARN_DAYS); !d.isAfter(today); d = d.plusDays(1)) {
            LocalDate from = max(fresh, d.minusDays(EARN_WINDOW));
            LocalDate until = d;
            long count = hits.stream().filter(h -> !h.isBefore(from) && h.isBefore(until)).count();
            if (count >= EARN_DAYS) {
                Treat earned = new Treat(UUID.randomUUID(), d, d, d.plusDays(USE_DAYS - 1), false, null, null);
                jdbc.update("INSERT INTO treat_meal (id, user_id, earned_on, use_from, use_by, postponed, created_at)"
                                + " VALUES (?, ?, ?, ?, ?, FALSE, ?)",
                        earned.id(), userId, Date.valueOf(d), Date.valueOf(d), Date.valueOf(earned.useBy()),
                        Timestamp.from(Instant.now()));
                if (!earned.useBy().isBefore(today)) {
                    return earned;
                }
                // Earned while away and already past its week: the next starts after it.
                fresh = earned.useBy().plusDays(1);
                d = fresh.plusDays(EARN_DAYS - 1);
            }
        }
        return null;
    }

    private boolean open(UUID userId, Treat t, LocalDate today) {
        if (today.isAfter(t.useBy())) {
            return false;
        }
        if (!t.postponed()) {
            return true;
        }
        // Still possible: days counted so far, plus every day still to close before the last day.
        int hits = hits(userId, t.useFrom(), min(today.minusDays(1), t.useBy())).size();
        long toCome = ChronoUnit.DAYS.between(max(today, t.useFrom()), t.useBy());
        return hits >= POSTPONED_DAYS || hits + toCome >= POSTPONED_DAYS;
    }

    private Treat latest(UUID userId) {
        List<Treat> rows = jdbc.query(
                "SELECT id, earned_on, use_from, use_by, postponed, used_on, cost FROM treat_meal"
                        + " WHERE user_id = ? ORDER BY earned_on DESC, created_at DESC LIMIT 1",
                (rs, i) -> new Treat(
                        rs.getObject("id", UUID.class),
                        rs.getDate("earned_on").toLocalDate(),
                        rs.getDate("use_from").toLocalDate(),
                        rs.getDate("use_by").toLocalDate(),
                        rs.getBoolean("postponed"),
                        rs.getDate("used_on") == null ? null : rs.getDate("used_on").toLocalDate(),
                        (Integer) rs.getObject("cost")),
                userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Days in the range that earned both the protein target and the calorie budget. */
    List<LocalDate> hits(UUID userId, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            return List.of();
        }
        return jdbc.query(
                "SELECT occurred_on FROM points_entry WHERE user_id = ? AND occurred_on BETWEEN ? AND ?"
                        + " AND rule_code IN ('PROTEIN_TARGET', 'CALORIE_BUDGET') AND amount > 0"
                        + " AND reversed = FALSE AND reverses_id IS NULL"
                        + " GROUP BY occurred_on HAVING COUNT(DISTINCT rule_code) = 2",
                (rs, i) -> rs.getDate(1).toLocalDate(),
                userId, Date.valueOf(from), Date.valueOf(to));
    }

    private static Status status(RuleConfig rule, State state, LocalDate useBy, boolean canPostpone, int postponedHits,
            int recentHits) {
        if (!rule.enabled()) {
            state = State.NONE;
            canPostpone = false;
        }
        return new Status(state, useBy, canPostpone, postponedHits, recentHits, rule.getInt("points"),
                rule.getInt("extraKcal"), rule.enabled());
    }

    private static ApiException conflict(String message) {
        return new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, message);
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    private static LocalDate max(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }
}
