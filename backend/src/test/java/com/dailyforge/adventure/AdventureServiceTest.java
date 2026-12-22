package com.dailyforge.adventure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.adventure.domain.BucketService;
import com.dailyforge.adventure.domain.CampaignService;
import com.dailyforge.adventure.domain.DareService;
import com.dailyforge.adventure.domain.EventService;
import com.dailyforge.adventure.domain.MysteryFinisherService;
import com.dailyforge.adventure.domain.PlannerService;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.journal.domain.JournalService;
import com.dailyforge.reward.RewardClockTestConfig;
import com.dailyforge.run.domain.RunService;
import com.dailyforge.run.domain.RunType;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.domain.WeightMode;
import com.dailyforge.workout.domain.WorkoutSetService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** The Adventure page (owner decisions 2026-12-12). */
@SpringBootTest
@Import(RewardClockTestConfig.class)
@ActiveProfiles("test")
class AdventureServiceTest {

    private static final UUID BENCH = UUID.fromString("0c2f5b20-0000-4000-8000-000000000001");
    /** A Friday. */
    private static final LocalDate FRIDAY = LocalDate.of(2026, 3, 13);

    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private RewardClockTestConfig.MutableClock clock;
    @Autowired private PlannerService planner;
    @Autowired private BucketService bucket;
    @Autowired private DareService dares;
    @Autowired private CampaignService campaign;
    @Autowired private com.dailyforge.adventure.domain.ChapterDetailService chapters;
    @Autowired private com.dailyforge.habit.domain.HabitService habits;
    @Autowired private com.dailyforge.habit.domain.HabitLogService habitLogs;
    @Autowired private EventService events;
    @Autowired private MysteryFinisherService mystery;
    @Autowired private JournalService journal;
    @Autowired private RunService runs;
    @Autowired private WorkoutSetService sets;
    @Autowired private JdbcTemplate jdbc;

    private void setToday(LocalDate date) {
        clock.set(date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
    }

    private int total(UUID user) {
        Integer n = jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ?", Integer.class, user);
        return n == null ? 0 : n;
    }

    private int chapterPayments(UUID user) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM points_entry WHERE user_id = ? AND rule_code = 'CAMPAIGN_CHAPTER'",
                Integer.class, user);
    }

    private void train(UUID user, LocalDate on) {
        setToday(on);
        sets.logSet(user, on, BENCH, null, null, BigDecimal.valueOf(60), WeightMode.COMBINED, null, 5);
    }

    @Test
    void readinessCountsTheTargetsForAnAdventureType() {
        UUID user = TestUsers.create(users, settings);
        setToday(FRIDAY.minusDays(3));
        runs.log(user, FRIDAY.minusDays(3), 6000, 2100, RunType.EASY, null, null);
        setToday(FRIDAY);

        var a = planner.add(user, "Bengaluru 5K", PlannerService.Kind.RACE_5K, FRIDAY.plusWeeks(6));

        assertThat(a.daysToGo()).isEqualTo(42);
        assertThat(a.checks()).anyMatch(c -> c.measure() == PlannerService.Measure.LONGEST_RUN_KM && c.met());
        assertThat(a.readiness()).isBetween(1, 99);
        assertThat(a.trainNext()).isNotBlank();
        assertThatThrownBy(() -> planner.add(user, "Past", PlannerService.Kind.TREK, FRIDAY.minusDays(1)))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void aBucketItemPaysOnceWritesTheJournalAndCanPayAgainAfterReopening() {
        UUID user = TestUsers.create(users, settings);
        setToday(FRIDAY);
        var item = bucket.add(user, "Sunrise at Nandi Hills");

        bucket.complete(user, item.id(), FRIDAY, null, "Up at 4:30, worth it.");
        int afterFirst = total(user);
        assertThat(journal.get(user, FRIDAY)).get().extracting(JournalService.Entry::note).asString()
                .contains("Sunrise at Nandi Hills").contains("worth it");

        bucket.complete(user, item.id(), FRIDAY, null, null);
        assertThat(total(user)).isEqualTo(afterFirst);

        bucket.reopen(user, item.id());
        assertThat(total(user)).isEqualTo(afterFirst - 100);
        bucket.complete(user, item.id(), FRIDAY, null, null);
        assertThat(total(user)).isEqualTo(afterFirst);
    }

    @Test
    void aWeekendDareIsAcceptedAndDoneOnlyFridayToSunday() {
        UUID user = TestUsers.create(users, settings);
        setToday(FRIDAY);
        var dare = dares.current(user);
        assertThat(dare.open()).isTrue();
        assertThat(dare.text()).isNotBlank();
        assertThat(dares.current(user).text()).isEqualTo(dare.text());

        dares.accept(user);
        setToday(FRIDAY.plusDays(2));
        dares.done(user);
        assertThat(total(user)).isEqualTo(30);
        assertThatThrownBy(() -> dares.done(user)).isInstanceOf(ApiException.class);

        setToday(FRIDAY.plusDays(3));
        var monday = dares.current(user);
        assertThat(monday.open()).isFalse();
        assertThat(monday.status()).isEqualTo(DareService.Status.DONE);
        assertThat(monday.nextOn()).isEqualTo(FRIDAY.plusDays(7));
        assertThatThrownBy(() -> dares.accept(user)).isInstanceOf(ApiException.class);
    }

    @Test
    void aCampaignChapterOpensWhenItsObjectiveIsMet() {
        UUID user = TestUsers.create(users, settings);
        setToday(FRIDAY);
        assertThat(campaign.status(user).chapters().get(0).current()).isTrue();

        train(user, FRIDAY);
        train(user, FRIDAY.plusDays(1));
        campaign.settle(user, FRIDAY.plusDays(1));
        assertThat(chapterPayments(user)).isZero();

        train(user, FRIDAY.plusDays(2));
        campaign.settle(user, FRIDAY.plusDays(2));
        var status = campaign.status(user);
        assertThat(status.chapters().get(0).finishedOn()).isEqualTo(FRIDAY.plusDays(2));
        assertThat(status.chapters().get(1).current()).isTrue();
        assertThat(status.chapters().get(1).progress()).isZero();
        assertThat(chapterPayments(user)).isEqualTo(1);
        assertThatThrownBy(() -> campaign.nextSeason(user)).isInstanceOf(ApiException.class);
    }

    @Test
    void aFinishedChapterTellsWhatItTook() {
        UUID user = TestUsers.create(users, settings);
        setToday(FRIDAY);
        campaign.status(user);
        for (int d = 0; d < 3; d++) train(user, FRIDAY.plusDays(d));
        campaign.settle(user, FRIDAY.plusDays(2));
        var first = chapters.detail(user, 1);
        assertThat(first.days()).isEqualTo(3);
        assertThat(first.summary()).isEqualTo("3 training days");
        assertThat(first.lines()).hasSize(3);
        assertThat(first.lines().get(0).text()).endsWith("1 set");
        assertThatThrownBy(() -> chapters.detail(user, 2)).isInstanceOf(ApiException.class);

        LocalDate runDay = FRIDAY.plusDays(4);
        setToday(runDay);
        runs.log(user, runDay, 10_400, 3900, RunType.LONG, null, null);
        campaign.settle(user, runDay);
        var second = chapters.detail(user, 2);
        assertThat(second.from()).isEqualTo(FRIDAY.plusDays(3));
        assertThat(second.summary()).isEqualTo("1 run, 10.4 km");

        // The streak as it stood that day, even after it has since been broken.
        var habit = habits.create(user, "Read", "book", 10, com.dailyforge.habit.domain.HabitType.NORMAL, 0, 20,
                new BigDecimal("1.5"), 127, runDay);
        for (int d = 0; d < 7; d++) {
            setToday(runDay.plusDays(d));
            habitLogs.log(habit.getId(), user, runDay.plusDays(d));
        }
        campaign.settle(user, runDay.plusDays(6));
        setToday(runDay.plusDays(20));
        var third = chapters.detail(user, 3);
        assertThat(third.lines()).extracting(l -> l.text()).containsExactly("Read, 7-day streak");
        assertThat(third.lines().get(0).date()).isEqualTo(runDay);
    }

    @Test
    void anEventFinishesInsideItsDatesAndPaysOnceAYear() {
        UUID user = TestUsers.create(users, settings);
        LocalDate april = LocalDate.of(2026, 4, 1);
        for (int d = 0; d < 5; d++) {
            setToday(april.plusDays(d));
            runs.log(user, april.plusDays(d), 10_000, 3600, RunType.EASY, null, null);
        }
        setToday(april.plusDays(4));

        events.settle(user, april.plusDays(4));
        events.settle(user, april.plusDays(4));

        var status = events.status(user);
        assertThat(status.badges()).extracting(EventService.Badge::key).contains("APR_50");
        assertThat(status.live()).anyMatch(l -> l.key().equals("APR_50") && l.finished());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM points_entry WHERE user_id = ? AND rule_code = 'EVENT_DONE'",
                Integer.class, user)).isEqualTo(1);
    }

    @Test
    void theMysteryCardStaysSealedUntilOpenedAndPaysWhenDone() {
        UUID user = TestUsers.create(users, settings);
        setToday(FRIDAY);
        var card = mystery.today(user);
        assertThat(card.gymDay()).isTrue();
        assertThat(card.finisher()).isNull();
        assertThatThrownBy(() -> mystery.done(user)).isInstanceOf(ApiException.class);

        var opened = mystery.open(user);
        assertThat(opened.finisher()).isNotNull();
        mystery.done(user);
        mystery.done(user);
        assertThat(total(user)).isEqualTo(20);
    }
}
