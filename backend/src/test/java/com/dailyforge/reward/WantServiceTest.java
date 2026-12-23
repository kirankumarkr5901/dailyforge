package com.dailyforge.reward;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.reward.domain.RewardService;
import com.dailyforge.reward.domain.WantService;
import com.dailyforge.reward.domain.WantService.Choice;
import com.dailyforge.reward.domain.WantService.Status;
import com.dailyforge.spend.domain.PointCostsService;
import com.dailyforge.testsupport.TestUsers;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** The want list (owner design 2026-12-23): wait by price, ask once, then decide. */
@SpringBootTest
@Import(RewardClockTestConfig.class)
@ActiveProfiles("test")
class WantServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 3, 12);

    @Autowired private WantService wants;
    @Autowired private RewardService rewards;
    @Autowired private PointsService points;
    @Autowired private PointCostsService costs;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private RewardClockTestConfig.MutableClock clock;

    private UUID user;

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    @BeforeEach
    void start() {
        setToday(DAY);
        user = TestUsers.create(users, settings);
    }

    private UUID add(String name, int price) {
        return wants.add(user, name, price).waiting().stream().filter(w -> w.name().equals(name)).findFirst().orElseThrow().id();
    }

    @Test
    void theWaitGrowsWithThePrice() {
        add("Bottle", 999);
        add("Shirt", 1_000);
        add("Shoes", 10_000);
        add("Phone", 10_001);

        assertThat(wants.list(user).waiting()).extracting(WantService.Want::daysLeft).containsExactly(7, 14, 14, 30);
        assertThatThrownBy(() -> wants.add(user, "Free", 0)).hasMessageContaining("price");
        assertThatThrownBy(() -> wants.add(user, "  ", 10)).hasMessageContaining("name");
    }

    @Test
    void lettingGoCountsAsNotSpentAndCanBeUndone() {
        UUID shoes = add("Shoes", 4_000);
        UUID book = add("Book", 500);
        wants.decide(user, book, Choice.BOUGHT, null);

        var after = wants.decide(user, shoes, Choice.DROP, null);
        assertThat(after.notSpent()).isEqualTo(4_000);
        assertThat(after.waiting()).isEmpty();
        assertThatThrownBy(() -> wants.decide(user, shoes, Choice.BOUGHT, null)).hasMessageContaining("already");

        var undone = wants.reopen(user, shoes);
        assertThat(undone.notSpent()).isZero();
        assertThat(undone.waiting().get(0).askOn()).isEqualTo(DAY.plusDays(14));
        // A typo is removed without counting as saved.
        assertThat(wants.delete(user, shoes).notSpent()).isZero();
    }

    private int balance() {
        return points.snapshot(user, ZoneOffset.UTC).total();
    }

    private void grant(int amount) {
        points.award(new com.dailyforge.points.domain.AwardCommand(user, DAY, com.dailyforge.points.domain.PointsCategory.GOAL,
                "TEST", amount, "TEST", UUID.randomUUID(), "test", "test:" + UUID.randomUUID()));
    }

    @Test
    void buyingBeforeTheWaitIsOverCostsWhatEarningItWouldAndUndoGivesItBack() {
        grant(1_000);
        UUID shoes = add("Shoes", 4_000);

        assertThat(wants.decide(user, shoes, Choice.BOUGHT, null).decided().get(0).charged()).isEqualTo(400);
        assertThat(balance()).isEqualTo(600);
        wants.reopen(user, shoes);
        assertThat(balance()).isEqualTo(1_000);
        wants.decide(user, shoes, Choice.BOUGHT, null); // charged again, not skipped as already paid
        assertThat(balance()).isEqualTo(600);
        wants.reopen(user, shoes);
        assertThat(balance()).isEqualTo(1_000);

        setToday(DAY.plusDays(14)); // waited it out
        assertThat(wants.decide(user, shoes, Choice.BOUGHT, null).decided().get(0).charged()).isZero();
        assertThat(balance()).isEqualTo(1_000);
    }

    @Test
    void aShortBalanceIsTakenToZeroAndNoFurther() {
        grant(150);
        UUID shoes = add("Shoes", 4_000);
        assertThat(wants.decide(user, shoes, Choice.BOUGHT, null).decided().get(0).charged()).isEqualTo(150);
        assertThat(balance()).isZero();
        UUID book = add("Book", 500);
        assertThat(wants.decide(user, book, Choice.BOUGHT, null).decided().get(0).charged()).isZero();
        assertThat(balance()).isZero();
    }

    @Test
    void waitingAgainAndEarningNeedTheWaitToBeOver() {
        UUID shoes = add("Shoes", 4_000);
        assertThatThrownBy(() -> wants.decide(user, shoes, Choice.EARN, null)).hasMessageContaining("isn't over");
        assertThatThrownBy(() -> wants.decide(user, shoes, Choice.WAIT, null)).hasMessageContaining("isn't over");

        setToday(DAY.plusDays(14));
        assertThat(wants.list(user).waiting().get(0).ready()).isTrue();
        var again = wants.decide(user, shoes, Choice.WAIT, null).waiting().get(0);
        assertThat(again.ready()).isFalse();
        assertThat(again.askOn()).isEqualTo(DAY.plusDays(28));
    }

    @Test
    void aWantBecomesOneRewardAtTheRateAndNeverComesOutOfTheMysteryBox() {
        UUID shoes = add("Shoes", 4_005);
        setToday(DAY.plusDays(14));
        assertThat(wants.list(user).waiting().get(0).points()).isEqualTo(401);
        costs.set(user, "WANT_RATE", "rupeesPerPoint", 5);

        wants.decide(user, shoes, Choice.EARN, null);

        var made = rewards.list(user);
        assertThat(made).hasSize(1);
        assertThat(made.get(0).getCost()).isEqualTo(801);
        assertThat(made.get(0).isRepeatable()).isFalse();
        assertThat(wants.list(user).decided().get(0).status()).isEqualTo(Status.EARNING);
        assertThatThrownBy(() -> wants.decide(user, shoes, Choice.EARN, null)).hasMessageContaining("already");
        assertThatThrownBy(() -> wants.reopen(user, shoes)).hasMessageContaining("can't be undone");

        points.award(AwardCommand.withoutSource(user, DAY, PointsCategory.ADJUSTMENT, "TEST_GRANT", 1_000, "t", "grant:" + UUID.randomUUID()));
        assertThatThrownBy(() -> rewards.mystery(user)).hasMessageContaining("Nothing can come out");
    }

    @Test
    void thePushAsksOncePerWaitAndOnlyAboutOpenItems() {
        UUID shoes = add("Shoes", 4_000);
        UUID shirt = add("Shirt", 2_000);
        wants.decide(user, shirt, Choice.DROP, null);
        assertThat(wants.claimDue(user, DAY.plusDays(13))).isEmpty();

        LocalDate over = DAY.plusDays(14);
        assertThat(wants.claimDue(user, over)).extracting(WantService.Want::name).containsExactly("Shoes");
        assertThat(wants.claimDue(user, over.plusDays(1))).isEmpty();

        setToday(over);
        wants.decide(user, shoes, Choice.WAIT, null);
        assertThat(wants.claimDue(user, over.plusDays(14))).hasSize(1);
    }

    @Test
    void someoneElsesWantIsNotFound() {
        UUID shoes = add("Shoes", 4_000);
        UUID other = TestUsers.create(users, settings);
        assertThatThrownBy(() -> wants.decide(other, shoes, Choice.DROP, null)).hasMessageContaining("not found");
        assertThatThrownBy(() -> wants.delete(other, shoes)).hasMessageContaining("not found");
    }
}
