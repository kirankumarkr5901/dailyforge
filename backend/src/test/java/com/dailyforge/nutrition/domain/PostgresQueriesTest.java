package com.dailyforge.nutrition.domain;

import static org.assertj.core.api.Assertions.assertThat;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The same queries on a real PostgreSQL, with every migration applied. H2 converted a
 * BIGINT SUM to Integer and a NUMERIC to Double where PostgreSQL refuses, which broke the
 * Nutrition page in production (owner-reported, 2026-12-19). This runs them for real.
 */
class PostgresQueriesTest {

    private static EmbeddedPostgres pg;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void start() throws Exception {
        pg = EmbeddedPostgres.start();
        Flyway.configure().dataSource(pg.getPostgresDatabase()).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(pg.getPostgresDatabase());
    }

    @AfterAll
    static void stop() throws Exception {
        if (pg != null) {
            pg.close();
        }
    }

    private static UUID user() {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO app_user (id, email, password_hash, display_name, created_at, updated_at)"
                + " VALUES (?, ?, 'x', 'Test', ?, ?)", id, id + "@example.com", now, now);
        return id;
    }

    @Test
    void aUsedTreatMealAddsItsCaloriesToThatDaysBudget() {
        UUID user = user();
        LocalDate day = LocalDate.of(2026, 12, 19);
        DietBreakBudget budgets = new DietBreakBudget(jdbc);
        assertThat(budgets.budgetFor(user, day, 2000)).isEqualTo(2000);

        jdbc.update("INSERT INTO treat_meal (id, user_id, earned_on, use_from, use_by, postponed, used_on, cost,"
                        + " extra_kcal, created_at) VALUES (?, ?, ?, ?, ?, FALSE, ?, 250, 700, ?)",
                UUID.randomUUID(), user, Date.valueOf(day.minusDays(2)), Date.valueOf(day.minusDays(2)),
                Date.valueOf(day.plusDays(4)), Date.valueOf(day), Timestamp.from(Instant.now()));
        assertThat(budgets.budgetFor(user, day, 2000)).isEqualTo(2700);
        assertThat(budgets.budgetFor(user, day.minusDays(1), 2000)).isEqualTo(2000);
    }

    @Test
    void aSavedLabelIsReadBackWithItsGrams() {
        UUID user = user();
        BarcodeFoodService foods = new BarcodeFoodService(jdbc, null);
        assertThat(foods.find(user, "8901063362703")).isNull();
        foods.save(user, "8901063362703", new BarcodeLookupService.Product(
                null, "Cake Gobbles", 5.2, 421, 19.5, 55.1, 1.2, 31, null, 60.0));
        var found = foods.find(user, "8901063362703");
        assertThat(found.kcal()).isEqualTo(421.0);
        assertThat(found.packG()).isEqualTo(60.0);
        assertThat(found.servingG()).isNull();
        // A second save replaces the first.
        foods.save(user, "8901063362703", new BarcodeLookupService.Product(
                null, "Cake Gobbles", 5.2, 425, 19.5, 55.1, 1.2, 31, 30.0, 60.0));
        assertThat(foods.find(user, "8901063362703").servingG()).isEqualTo(30.0);
    }

    @Test
    void aTreatDayCountsOnlyWithBothProteinAndCalories() {
        UUID user = user();
        LocalDate day = LocalDate.of(2026, 12, 10);
        Timestamp now = Timestamp.from(Instant.now());
        for (String rule : new String[] {"PROTEIN_TARGET", "CALORIE_BUDGET"}) {
            jdbc.update("INSERT INTO points_entry (id, user_id, occurred_on, category, rule_code, amount, description,"
                            + " idempotency_key, created_at, updated_at) VALUES (?, ?, ?, 'NUTRITION', ?, 10, 't', ?, ?, ?)",
                    UUID.randomUUID(), user, Date.valueOf(day), rule, UUID.randomUUID().toString(), now, now);
        }
        jdbc.update("INSERT INTO points_entry (id, user_id, occurred_on, category, rule_code, amount, description,"
                        + " idempotency_key, created_at, updated_at) VALUES (?, ?, ?, 'NUTRITION', 'PROTEIN_TARGET', 10, 't', ?, ?, ?)",
                UUID.randomUUID(), user, Date.valueOf(day.plusDays(1)), UUID.randomUUID().toString(), now, now);
        TreatMealService treats = new TreatMealService(jdbc, null, null, null);
        assertThat(treats.hits(user, day.minusDays(3), day.plusDays(3))).containsExactly(day);
    }

    /** Want list of 2026-12-23: read back, and asked about once. */
    @Test
    void aWantIsClaimedForItsPushOnce() {
        UUID user = user();
        LocalDate day = LocalDate.of(2026, 12, 23);
        jdbc.update("INSERT INTO reward_want (id, user_id, name, price, added_on, ask_on, status, created_at) VALUES (?, ?, 'Shoes', 4000, ?, ?, 'WAITING', ?)",
                UUID.randomUUID(), user, Date.valueOf(day), Date.valueOf(day.plusDays(14)), Timestamp.from(Instant.now()));
        var wants = new com.dailyforge.reward.domain.WantService(jdbc, null, null, null, null, null);
        assertThat(wants.claimDue(user, day)).isEmpty();
        assertThat(wants.claimDue(user, day.plusDays(14))).singleElement().satisfies(w -> assertThat(w.price()).isEqualTo(4000));
        assertThat(wants.claimDue(user, day.plusDays(15))).isEmpty();
    }

    /** The Gauntlet of 2026-12-23: dealing twice must not abort, and every column reads back. */
    @Test
    void aGauntletCardIsDealtOnceAndReadBack() {
        UUID user = user();
        LocalDate monday = LocalDate.of(2026, 12, 21);
        LocalDate day = monday.datesUntil(monday.plusWeeks(1))
                .filter(d -> com.dailyforge.adventure.domain.GauntletService.opensOn(user, d)).findFirst().orElseThrow();
        var gauntlet = new com.dailyforge.adventure.domain.GauntletService(jdbc, null, null, null, null, null);
        assertThat(gauntlet.claimPush(user, day)).isTrue();
        assertThat(gauntlet.claimPush(user, day)).isFalse();
        assertThat(gauntlet.addOwn(user, "Swim 20 lengths")).isEqualTo(gauntlet.own(user).get(0));
    }

    /** Goals round of 2026-12-22: marking a checkpoint twice must not abort the transaction. */
    @Test
    void aGoalCheckpointIsMarkedOnce() {
        UUID user = user();
        UUID goal = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO goal (id, user_id, title, kind, period_type, start_date, status, year_goal, created_at, updated_at)"
                + " VALUES (?, ?, 'Run', 'RUN_DISTANCE', 'YEAR', ?, 'ACTIVE', TRUE, ?, ?)",
                goal, user, Date.valueOf(LocalDate.of(2027, 1, 1)), now, now);
        String mark = "INSERT INTO goal_checkpoint (goal_id, quarter, reached_on) VALUES (?, 1, ?) ON CONFLICT DO NOTHING";
        assertThat(jdbc.update(mark, goal, Date.valueOf(LocalDate.of(2027, 3, 1)))).isEqualTo(1);
        assertThat(jdbc.update(mark, goal, Date.valueOf(LocalDate.of(2027, 3, 2)))).isZero();
        assertThat(new com.dailyforge.goal.domain.GoalCheckpoints(jdbc).reached(goal)).containsEntry(1, LocalDate.of(2027, 3, 1));
    }
}
