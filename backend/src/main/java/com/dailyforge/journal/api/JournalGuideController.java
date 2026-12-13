package com.dailyforge.journal.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.journal.api.JournalController.EntryResponse;
import com.dailyforge.journal.domain.JournalGuideService;
import com.dailyforge.journal.domain.JournalService;
import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The guided journal: tonight's page, the month mosaic, wins jar, words and the week. Never read by any AI. */
@RestController
@RequestMapping("/api/v1/journal")
public class JournalGuideController {

    private final JournalGuideService guide;
    private final JournalService journal;
    private final CurrentUser currentUser;

    public JournalGuideController(JournalGuideService guide, JournalService journal, CurrentUser currentUser) {
        this.guide = guide;
        this.journal = journal;
        this.currentUser = currentUser;
    }

    public record QuestionResponse(String key, String kind, String tag, String title, String why, List<String> options,
            String hint) {
        static QuestionResponse of(JournalGuideService.Question q) {
            return new QuestionResponse(q.key(), q.kind(), q.tag(), q.title(), q.why(), q.options(), q.hint());
        }
    }

    public record TonightResponse(LocalDate date, int page, int streak, int winsInJar, List<String> day,
            List<QuestionResponse> questions, QuestionResponse wildcard, EntryResponse entry) {}

    public record MoodRequest(Integer mood) {}

    public record SealRequest(int mood, List<JournalGuideService.AnswerIn> answers) {}

    public record SealResponse(EntryResponse entry, PointsEnvelope points, String sticker, int page, int streak,
            int winsInJar) {}

    public record FocusRequest(LocalDate weekStart, String focus) {}

    @GetMapping("/tonight")
    public TonightResponse tonight(@RequestParam LocalDate date) {
        JournalGuideService.Tonight t = guide.tonight(currentUser.require(), date);
        return new TonightResponse(t.date(), t.page(), t.streak(), t.winsInJar(), t.day(),
                t.questions().stream().map(QuestionResponse::of).toList(), QuestionResponse.of(t.wildcard()),
                t.entry() == null ? null : EntryResponse.of(t.entry()));
    }

    @PutMapping("/{date}/mood")
    public EntryResponse mood(@PathVariable LocalDate date, @RequestBody MoodRequest request) {
        return EntryResponse.of(journal.setMood(currentUser.require(), date, request.mood()));
    }

    @PostMapping("/{date}/seal")
    public SealResponse seal(@PathVariable LocalDate date, @RequestBody SealRequest request) {
        JournalGuideService.Sealed s = guide.seal(currentUser.require(), date, request.mood(), request.answers());
        return new SealResponse(EntryResponse.of(s.entry()), PointsEnvelope.of(s.points()), s.stickerLabel(), s.page(),
                s.streak(), s.winsInJar());
    }

    @GetMapping("/month")
    public List<JournalGuideService.MonthDay> month(@RequestParam YearMonth month) {
        return guide.month(currentUser.require(), month).stream()
                .map(d -> new JournalGuideService.MonthDay(d.date(), d.mood(), JournalGuideService.stickerLabel(d.sticker()), d.preview()))
                .toList();
    }

    @GetMapping("/wins")
    public List<JournalGuideService.Win> wins() {
        return guide.wins(currentUser.require());
    }

    @GetMapping("/words")
    public List<JournalGuideService.Word> words() {
        return guide.words(currentUser.require());
    }

    @GetMapping("/week")
    public JournalGuideService.Week week(@RequestParam LocalDate date) {
        return guide.week(currentUser.require(), date);
    }

    @PutMapping("/week/focus")
    public void focus(@RequestBody FocusRequest request) {
        guide.setFocus(currentUser.require(), request.weekStart(), request.focus());
    }
}
