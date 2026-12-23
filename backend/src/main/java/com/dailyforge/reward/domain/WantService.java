package com.dailyforge.reward.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.reward.repo.RewardRepository;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The want list (owner design 2026-12-23): instead of buying something on impulse, write it
 * down. After a wait that grows with the price, one push asks whether it is still wanted.
 * What was let go adds up to a "not spent" total; what is still wanted can become a reward.
 */
@Service
public class WantService {

    public enum Status { WAITING, DROPPED, BOUGHT, EARNING }

    public enum Choice { DROP, BOUGHT, WAIT, EARN }

    static final int MAX_PRICE = 10_000_000;
    private static final int MAX_POINTS = 100_000;
    private static final String EARLY_SOURCE = "WANT_EARLY";

    /** {@code ready}: its wait is over and it has no answer yet. {@code points}: the
     * suggested reward price, and what buying it early costs. {@code charged}: what buying it early took. */
    public record Want(UUID id, String name, int price, LocalDate addedOn, LocalDate askOn, int daysLeft, boolean ready,
                       Status status, LocalDate decidedOn, int points, int charged) {}

    /** {@code decided}: newest first. {@code notSpent}: rupees of everything let go. */
    public record WantList(List<Want> waiting, List<Want> decided, long notSpent) {}

    private record Row(UUID id, String name, int price, LocalDate addedOn, LocalDate askOn, Status status, LocalDate decidedOn, int charged) {}

    private final JdbcTemplate jdbc;
    private final IdentityService identity;
    private final PointsRuleConfigService rules;
    private final RewardService rewards;
    private final RewardRepository rewardRepository;
    private final PointsService pointsService;

    public WantService(JdbcTemplate jdbc, IdentityService identity, PointsRuleConfigService rules, RewardService rewards,
                       RewardRepository rewardRepository, PointsService pointsService) {
        this.pointsService = pointsService;
        this.jdbc = jdbc;
        this.identity = identity;
        this.rules = rules;
        this.rewards = rewards;
        this.rewardRepository = rewardRepository;
    }

    /** Under ₹1,000 a week, up to ₹10,000 two weeks, above that a month. */
    static int waitDays(int price) {
        return price < 1_000 ? 7 : price <= 10_000 ? 14 : 30;
    }

    static int pointsFor(int price, int rupeesPerPoint) {
        int rate = Math.max(1, rupeesPerPoint);
        return Math.min(MAX_POINTS, (price + rate - 1) / rate);
    }

    @Transactional(readOnly = true)
    public WantList list(UUID userId) {
        LocalDate today = identity.today(userId);
        int rate = rules.get("WANT_RATE", userId).getInt("rupeesPerPoint");
        List<Want> all = rows(userId).stream().map(r -> view(r, today, rate)).toList();
        return new WantList(
                all.stream().filter(w -> w.status() == Status.WAITING).toList(),
                all.stream().filter(w -> w.status() != Status.WAITING)
                        .sorted(Comparator.comparing(Want::decidedOn).reversed()).toList(),
                all.stream().filter(w -> w.status() == Status.DROPPED).mapToLong(Want::price).sum());
    }

    @Transactional
    public WantList add(UUID userId, String name, int price) {
        String text = name == null ? "" : name.strip();
        if (text.isEmpty() || text.length() > 120) {
            throw ApiException.outOfRange("name", "Give it a name of up to 120 characters.");
        }
        if (price < 1 || price > MAX_PRICE) {
            throw ApiException.outOfRange("price", "Enter a price between ₹1 and ₹1 crore.");
        }
        LocalDate today = identity.today(userId);
        jdbc.update("INSERT INTO reward_want (id, user_id, name, price, added_on, ask_on, status, created_at) VALUES (?, ?, ?, ?, ?, ?, 'WAITING', ?)",
                UUID.randomUUID(), userId, text, price, Date.valueOf(today), Date.valueOf(today.plusDays(waitDays(price))),
                Timestamp.from(Instant.now()));
        return list(userId);
    }

    /**
     * Letting go of it, or owning up to buying it, is possible any time. Waiting again and
     * earning it are answers to the question, so they need the wait to be over. Buying it before
     * then costs what earning it would have (owner decision 2026-12-23), or whatever is left.
     *
     * @param points what the reward should cost; null takes the suggested price
     */
    @Transactional
    public WantList decide(UUID userId, UUID id, Choice choice, Integer points) {
        LocalDate today = identity.today(userId);
        Row want = require(userId, id);
        if (want.status() != Status.WAITING) {
            throw alreadyDecided();
        }
        if ((choice == Choice.WAIT || choice == Choice.EARN) && want.askOn().isAfter(today)) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "Its wait isn't over yet.");
        }
        if (choice == Choice.WAIT) {
            jdbc.update("UPDATE reward_want SET ask_on = ?, notified_on = NULL WHERE id = ? AND status = 'WAITING'",
                    Date.valueOf(today.plusDays(waitDays(want.price()))), id);
            return list(userId);
        }
        Status status = switch (choice) {
            case DROP -> Status.DROPPED;
            case BOUGHT -> Status.BOUGHT;
            default -> Status.EARNING;
        };
        // Claimed before the reward is made, so two taps can't make two rewards.
        if (jdbc.update("UPDATE reward_want SET status = ?, decided_on = ? WHERE id = ? AND status = 'WAITING'",
                status.name(), Date.valueOf(today), id) == 0) {
            throw alreadyDecided();
        }
        if (choice == Choice.BOUGHT && want.askOn().isAfter(today)) {
            chargeEarly(userId, want, today);
        }
        if (choice == Choice.EARN) {
            int cost = points != null ? points
                    : pointsFor(want.price(), rules.get("WANT_RATE", userId).getInt("rupeesPerPoint"));
            if (cost < 1 || cost > MAX_POINTS) {
                throw ApiException.outOfRange("points", "Pick between 1 and 100,000 points.");
            }
            Reward reward = rewards.create(userId, want.name(), cost, "gift", RewardTier.MONTHLY, false, null);
            rewardRepository.flush(); // the plain SQL below needs the row to be there
            jdbc.update("UPDATE reward_want SET reward_id = ? WHERE id = ?", reward.getId(), id);
        }
        return list(userId);
    }

    private void chargeEarly(UUID userId, Row want, LocalDate today) {
        int cost = pointsFor(want.price(), rules.get("WANT_RATE", userId).getInt("rupeesPerPoint"));
        int charge = Math.min(cost, Math.max(0, pointsService.snapshot(userId, identity.zoneOf(userId)).total()));
        if (charge == 0) {
            return;
        }
        jdbc.update("UPDATE reward_want SET charged = ? WHERE id = ?", charge, want.id());
        // A fresh key each time: it can be bought, undone and bought again.
        pointsService.award(new AwardCommand(userId, today, PointsCategory.REWARD, "WANT_RATE", -charge, EARLY_SOURCE, want.id(),
                "Bought before the wait was over: " + want.name(), "want-early:" + UUID.randomUUID()));
    }

    /** Undoes "don't want it" or "bought it", giving back what buying early took. A want that became a reward is managed there. */
    @Transactional
    public WantList reopen(UUID userId, UUID id) {
        require(userId, id);
        if (jdbc.update("UPDATE reward_want SET status = 'WAITING', decided_on = NULL, charged = 0 WHERE id = ? AND status IN ('DROPPED', 'BOUGHT')", id) == 0) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That can't be undone.");
        }
        pointsService.reverseBySource(EARLY_SOURCE, id, "Early purchase undone");
        return list(userId);
    }

    /** For a typo or a duplicate: gone, and not counted as money saved. */
    @Transactional
    public WantList delete(UUID userId, UUID id) {
        require(userId, id);
        jdbc.update("DELETE FROM reward_want WHERE id = ?", id);
        return list(userId);
    }

    /** Wants whose wait is over and that nobody has been asked about yet, claimed so the push goes out once. */
    @Transactional
    public List<Want> claimDue(UUID userId, LocalDate today) {
        List<UUID> due = jdbc.query(
                "SELECT id FROM reward_want WHERE user_id = ? AND status = 'WAITING' AND ask_on <= ? AND notified_on IS NULL",
                (rs, i) -> rs.getObject(1, UUID.class), userId, Date.valueOf(today));
        List<UUID> claimed = due.stream()
                .filter(id -> jdbc.update("UPDATE reward_want SET notified_on = ? WHERE id = ? AND notified_on IS NULL",
                        Date.valueOf(today), id) == 1)
                .toList();
        return rows(userId).stream().filter(r -> claimed.contains(r.id())).map(r -> view(r, today, 1)).toList();
    }

    private static Want view(Row r, LocalDate today, int rate) {
        int left = (int) Math.max(0, ChronoUnit.DAYS.between(today, r.askOn()));
        return new Want(r.id(), r.name(), r.price(), r.addedOn(), r.askOn(), left,
                r.status() == Status.WAITING && left == 0, r.status(), r.decidedOn(), pointsFor(r.price(), rate), r.charged());
    }

    private List<Row> rows(UUID userId) {
        return jdbc.query(
                "SELECT id, name, price, added_on, ask_on, status, decided_on, charged FROM reward_want WHERE user_id = ? ORDER BY ask_on, created_at",
                (rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getDate(4).toLocalDate(),
                        rs.getDate(5).toLocalDate(), Status.valueOf(rs.getString(6)),
                        rs.getDate(7) == null ? null : rs.getDate(7).toLocalDate(), rs.getInt(8)),
                userId);
    }

    private Row require(UUID userId, UUID id) {
        return rows(userId).stream().filter(r -> r.id().equals(id)).findFirst()
                .orElseThrow(() -> ApiException.notFound("That item"));
    }

    private static ApiException alreadyDecided() {
        return new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "You've already decided on that one.");
    }
}
