package com.dailyforge.journal.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Which questions tonight's page asks, how answers become words, and which sticker it earns. */
class JournalGuideQuestionsTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 13);

    private static JournalGuideService.Facts facts(int sets, String pr, double runKm, int done, int total, String open,
            boolean food, int protein, String focus) {
        return new JournalGuideService.Facts(sets > 0 ? "Push" : null, sets, sets > 0 ? "Bench Press 85 kg" : null, pr,
                pr == null ? null : "85 kg × 5", runKm, done, total, open, food, protein, 150, 140, focus);
    }

    @Test
    void aNewBestAndAMissedHabitComeFirstThenTheWin() {
        var q = JournalGuideService.questions(facts(18, "Bench Press", 0, 6, 8, "Reading", true, 120, null), DAY);
        assertThat(q).extracting(JournalGuideService.Question::kind).containsExactly("TRAINING", "HABIT", "WIN");
        assertThat(q.get(0).title()).isEqualTo("New best on Bench Press: 85 kg × 5. How did it feel?");
        assertThat(q.get(1).title()).isEqualTo("Reading isn't ticked yet. What got in the way?");
        assertThat(q.get(2).options()).containsExactly("New best on Bench Press", "6 of 8 habits", "Rested well", "Something else");
    }

    @Test
    void anEmptyRestDayStillGetsTwoQuestions() {
        var q = JournalGuideService.questions(facts(0, null, 0, 0, 0, null, false, 0, null), DAY);
        assertThat(q).extracting(JournalGuideService.Question::key).containsExactly("rest", "energy", "win");
        assertThat(q.get(2).options()).containsExactly("Got through the day", "Rested well", "Something else");
    }

    @Test
    void lastWeeksFocusIsAskedFirstOnSunday() {
        var q = JournalGuideService.questions(facts(10, null, 5.2, 8, 8, null, false, 0, "Sleep earlier"), DAY);
        assertThat(q).extracting(JournalGuideService.Question::kind).containsExactly("FOCUS", "TRAINING", "WIN");
        assertThat(q.get(2).options()).contains("Push day done", "5.2 km run", "All habits done");
    }

    @Test
    void answersBecomeSentences() {
        var run = JournalGuideService.questions(facts(0, null, 5.2, 0, 0, null, false, 0, null), DAY).get(0);
        assertThat(JournalGuideService.sentence(run, "Hard", "legs heavy at the start"))
                .isEqualTo("The 5.2 km run felt hard. Legs heavy at the start.");
        assertThat(JournalGuideService.sentence(run, "Easy", "")).isEqualTo("The 5.2 km run felt easy.");
    }

    @Test
    void theWildcardIsTheSameAllNightAndChangesDaily() {
        var a = JournalGuideService.wildcard(DAY);
        assertThat(JournalGuideService.wildcard(DAY).title()).isEqualTo(a.title());
        assertThat(JournalGuideService.wildcard(DAY.plusDays(1)).title()).isNotEqualTo(a.title());
        assertThat(a.options()).hasSize(4);
    }

    @Test
    void stickersFollowTheDay() {
        var answer = new JournalService.Answer("TRAINING", "Push day", "q", "Rough", "");
        assertThat(JournalGuideService.sticker(facts(18, "Bench Press", 0, 0, 0, null, false, 0, null), 3, List.of()))
                .isEqualTo("NEW_BEST");
        assertThat(JournalGuideService.sticker(facts(18, null, 0, 0, 0, null, false, 0, null), 4, List.of(answer)))
                .isEqualTo("SHOWED_UP");
        assertThat(JournalGuideService.sticker(facts(0, null, 0, 0, 0, null, false, 0, null), 5, List.of())).isEqualTo("BLAZING");
        assertThat(JournalGuideService.sticker(facts(0, null, 0, 8, 8, null, false, 0, null), 4, List.of())).isEqualTo("CLEAN_SWEEP");
        assertThat(JournalGuideService.sticker(facts(0, null, 0, 2, 8, null, false, 0, null), 3, List.of())).isEqualTo("HONEST");
    }
}
