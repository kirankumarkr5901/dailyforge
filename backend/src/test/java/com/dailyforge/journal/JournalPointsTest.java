package com.dailyforge.journal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.journal.domain.JournalService;
import com.dailyforge.points.repo.PointsEntryRepository;
import com.dailyforge.testsupport.TestUsers;
import com.dailyforge.workout.WorkoutClockTestConfig;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/** Journal points: today and yesterday pay once; older days can be written but don't pay. */
@SpringBootTest
@Import(WorkoutClockTestConfig.class)
@ActiveProfiles("test")
class JournalPointsTest {

    @Autowired private JournalService journal;
    @Autowired private PointsEntryRepository entries;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;
    @Autowired private WorkoutClockTestConfig.MutableClock clock;

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 11);

    private long paid(UUID user) {
        return entries.findAllByUserIdAndSourceTypeAndReversedFalseAndReversesIdIsNull(user, "JOURNAL_DAY").size();
    }

    @Test
    void todayAndYesterdayPayOnceOlderDaysAndShortNotesDont() {
        clock.set(TODAY.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 20));
        UUID user = TestUsers.create(users, settings);

        journal.save(user, TODAY, "Short", "", "");
        assertThat(paid(user)).isZero();
        var w = journal.save(user, TODAY, "Trained legs, felt strong after.", "PR on squat", "");
        assertThat(paid(user)).isEqualTo(1);
        assertThat(w.entry().earned()).isTrue();
        journal.save(user, TODAY, "Trained legs, felt strong after. Edited.", "PR on squat", "Family");
        assertThat(paid(user)).isEqualTo(1);

        journal.save(user, TODAY.minusDays(1), "", "Finished the report early", "");
        assertThat(paid(user)).isEqualTo(2);

        var old = journal.save(user, TODAY.minusDays(3), "Back-filled a quiet day off.", "", "");
        assertThat(old.entry().earned()).isFalse();
        assertThat(paid(user)).isEqualTo(2);

        // Emptying an entry deletes it and takes its points back.
        assertThat(journal.save(user, TODAY, "  ", "", "").entry()).isNull();
        assertThat(paid(user)).isEqualTo(1);
    }

    @Test
    void searchFindsEntriesAndFutureDaysAreRefused() {
        clock.set(TODAY.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 9));
        UUID user = TestUsers.create(users, settings);
        journal.save(user, TODAY, "Long walk by the lake 100% worth it", "", "");
        journal.save(user, TODAY.minusDays(1), "Rainy day indoors", "", "Good tea");

        assertThat(journal.list(user, null, "LAKE", 20)).extracting(JournalService.Entry::date).containsExactly(TODAY);
        assertThat(journal.list(user, null, "tea", 20)).extracting(JournalService.Entry::date).containsExactly(TODAY.minusDays(1));
        assertThat(journal.list(user, null, "100%", 20)).hasSize(1);
        assertThat(journal.list(user, TODAY, null, 20)).hasSize(1);
        assertThatThrownBy(() -> journal.save(user, TODAY.plusDays(1), "Tomorrow's plans written early", "", ""))
                .isInstanceOf(ApiException.class);
    }
}
