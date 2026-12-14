package com.dailyforge.journal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.journal.domain.JournalGuideService;
import com.dailyforge.journal.domain.JournalGuideService.AnswerIn;
import com.dailyforge.journal.domain.JournalService;
import com.dailyforge.points.repo.PointsEntryRepository;
import com.dailyforge.run.domain.RunService;
import com.dailyforge.run.domain.RunType;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.WorkoutClockTestConfig;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Tonight's page end to end: questions from the day, the mood alone pays nothing, sealing pays once. */
@SpringBootTest
@Import(WorkoutClockTestConfig.class)
@ActiveProfiles("test")
class JournalGuideTest {

    @Autowired private JournalGuideService guide;
    @Autowired private JournalService journal;
    @Autowired private RunService runs;
    @Autowired private PointsEntryRepository entries;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private WorkoutClockTestConfig.MutableClock clock;
    @Autowired private com.dailyforge.journal.domain.SealedPageRepair repair;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private static final LocalDate SUNDAY = LocalDate.of(2026, 3, 15);

    private long paid(UUID user) {
        return entries.findAllByUserIdAndSourceTypeAndReversedFalseAndReversesIdIsNull(user, "JOURNAL_DAY").size();
    }

    @Test
    void tonightsPageAsksAboutTheDayAndSealingWritesThePage() {
        clock.set(SUNDAY.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 21));
        UUID user = TestUsers.create(users, settings);
        runs.log(user, SUNDAY, 5200, 1800, RunType.EASY, null, null);

        var tonight = guide.tonight(user, SUNDAY);
        assertThat(tonight.day()).contains("5.2 km run");
        assertThat(tonight.questions().get(0).title()).isEqualTo("You ran 5.2 km. How did it feel?");
        assertThat(guide.firstQuestion(user, SUNDAY)).isEqualTo("You ran 5.2 km. How did it feel?");

        // The flame alone is saved but pays nothing, and an empty text save keeps it.
        journal.setMood(user, SUNDAY, 4);
        assertThat(paid(user)).isZero();
        assertThat(journal.save(user, SUNDAY, "", "", "").entry().mood()).isEqualTo(4);

        String second = tonight.questions().get(1).key();
        var sealed = guide.seal(user, SUNDAY, 4, List.of(
                new AnswerIn("run", "Hard", "legs heavy at the start"),
                new AnswerIn(second, tonight.questions().get(1).options().get(0), ""),
                new AnswerIn("win", "5.2 km run", "")));
        assertThat(sealed.entry().note()).startsWith("Felt good tonight. The 5.2 km run felt hard. Legs heavy at the start.")
                .endsWith("Win: 5.2 km run.");
        assertThat(sealed.entry().win()).isEqualTo("5.2 km run");
        assertThat(sealed.entry().guided()).isTrue();
        assertThat(sealed.stickerLabel()).isEqualTo("Showed up anyway");
        assertThat(sealed.page()).isEqualTo(1);
        assertThat(sealed.streak()).isEqualTo(1);
        assertThat(sealed.winsInJar()).isEqualTo(1);
        assertThat(paid(user)).isEqualTo(1);
        assertThat(guide.firstQuestion(user, SUNDAY)).isNull();

        assertThatThrownBy(() -> guide.seal(user, SUNDAY, 4, List.of(new AnswerIn("win", "Again", ""))))
                .isInstanceOf(ApiException.class);
        assertThat(guide.month(user, YearMonth.of(2026, 3))).singleElement()
                .satisfies(d -> assertThat(d.mood()).isEqualTo(4))
                .satisfies(d -> assertThat(d.preview()).startsWith("The 5.2 km run felt hard."));
        assertThat(guide.wins(user)).extracting(JournalGuideService.Win::win).containsExactly("5.2 km run");
    }

    @Test
    void sealingNeedsAnAnswerAndTheWildcardCountsOnce() {
        clock.set(SUNDAY.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 21));
        UUID user = TestUsers.create(users, settings);
        assertThatThrownBy(() -> guide.seal(user, SUNDAY, 3, List.of())).isInstanceOf(ApiException.class);
        assertThat(paid(user)).isZero();

        var wild = guide.tonight(user, SUNDAY).wildcard();
        var sealed = guide.seal(user, SUNDAY, 3, List.of(
                new AnswerIn("wild", wild.options().get(0), ""), new AnswerIn("wild", wild.options().get(1), "")));
        assertThat(sealed.entry().note()).containsIgnoringCase(wild.options().get(0)).doesNotContainIgnoringCase(wild.options().get(1));
        assertThat(paid(user)).isEqualTo(1);
    }

    @Test
    void theWeekSpotsAPatternAndNextSundayAsksAboutTheFocus() {
        clock.set(SUNDAY.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 21));
        UUID user = TestUsers.create(users, settings);
        for (int i = 0; i < 3; i++) {
            LocalDate d = SUNDAY.minusDays(i);
            journal.finishGuided(user, d, 2 + i, "Felt okay tonight. Reading wasn't ticked: tired. #knee", "", "HONEST",
                    List.of(new JournalService.Answer("HABIT", "Reading", "q", "Tired", "")));
        }
        var week = guide.week(user, SUNDAY);
        assertThat(week.weekStart()).isEqualTo(SUNDAY.minusDays(6));
        assertThat(week.pages()).isEqualTo(3);
        assertThat(week.lines()).anyMatch(l -> l.equals("Pattern: Reading went unticked 3 times, every time because of \"tired\"."));
        assertThat(week.focusOptions()).first().isEqualTo("Reading every day");
        assertThat(guide.words(user)).extracting(JournalGuideService.Word::text).contains("tired", "#knee");

        guide.setFocus(user, SUNDAY.plusDays(1), "Reading every day");
        assertThat(guide.week(user, SUNDAY).focus()).isEqualTo("Reading every day");
        LocalDate nextSunday = SUNDAY.plusDays(7);
        clock.set(nextSunday.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 21));
        var q = guide.tonight(user, nextSunday).questions().get(0);
        assertThat(q.kind()).isEqualTo("FOCUS");
        guide.seal(user, nextSunday, 4, List.of(new AnswerIn("focus", "Mostly", "")));
        assertThat(guide.week(user, nextSunday).lastFocusResult()).isEqualTo("Mostly");
    }

    @Test
    void aSealedPageWhoseWordsWereWipedIsWrittenAgainFromItsAnswers() {
        clock.set(SUNDAY.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 21));
        UUID user = TestUsers.create(users, settings);
        runs.log(user, SUNDAY, 5200, 1800, RunType.EASY, null, null);
        guide.seal(user, SUNDAY, 4, List.of(
                new AnswerIn("run", "Hard", "legs heavy"), new AnswerIn("win", "5.2 km run", "")));
        // A save can no longer blank a sealed page...
        journal.save(user, SUNDAY, "", "", "");
        assertThat(journal.get(user, SUNDAY).orElseThrow().note()).isNotEmpty();
        // ...but pages the bug already emptied look like this, and keep their points.
        jdbc.update("UPDATE journal_entry SET note = '', win = '' WHERE user_id = ?", user);
        assertThat(paid(user)).isEqualTo(1);

        repair.repair();
        var page = journal.get(user, SUNDAY).orElseThrow();
        assertThat(page.note()).isEqualTo("Felt good tonight. You ran 5.2 km, felt hard. Legs heavy. Win: 5.2 km run.");
        assertThat(page.win()).isEqualTo("5.2 km run");
        repair.repair(); // nothing more to do
        assertThat(journal.get(user, SUNDAY).orElseThrow().note()).isEqualTo(page.note());
    }
}
