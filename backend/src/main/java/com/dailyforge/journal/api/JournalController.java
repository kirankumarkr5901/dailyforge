package com.dailyforge.journal.api;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.journal.domain.JournalGuideService;
import com.dailyforge.journal.domain.JournalService;
import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The private daily journal. Never read by any AI feature. */
@RestController
@RequestMapping("/api/v1/journal")
public class JournalController {

    private final JournalService journal;
    private final CurrentUser currentUser;

    public JournalController(JournalService journal, CurrentUser currentUser) {
        this.journal = journal;
        this.currentUser = currentUser;
    }

    public record EntryResponse(LocalDate date, String note, String win, String grateful, boolean earned, Instant updatedAt,
            Integer mood, boolean guided, String sticker) {
        static EntryResponse of(JournalService.Entry e) {
            return new EntryResponse(e.date(), e.note(), e.win(), e.grateful(), e.earned(), e.updatedAt(),
                    e.mood(), e.guided(), JournalGuideService.stickerLabel(e.sticker()));
        }
    }

    public record ListResponse(List<EntryResponse> entries) {}

    public record SaveRequest(String note, String win, String grateful) {}

    /** {@code entry} is null when the save emptied the day (and so deleted it). */
    public record SaveResponse(EntryResponse entry, PointsEnvelope points) {}

    @GetMapping
    public ListResponse list(
            @RequestParam(required = false) LocalDate before,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "20") int limit) {
        return new ListResponse(journal.list(currentUser.require(), before, q, limit).stream()
                .map(EntryResponse::of)
                .toList());
    }

    @GetMapping("/{date}")
    public EntryResponse get(@PathVariable LocalDate date) {
        return journal.get(currentUser.require(), date)
                .map(EntryResponse::of)
                .orElseThrow(() -> ApiException.notFound("That entry"));
    }

    @PutMapping("/{date}")
    public SaveResponse save(@PathVariable LocalDate date, @RequestBody SaveRequest request) {
        JournalService.Write w = journal.save(currentUser.require(), date, request.note(), request.win(), request.grateful());
        return new SaveResponse(w.entry() == null ? null : EntryResponse.of(w.entry()), PointsEnvelope.of(w.points()));
    }

    @DeleteMapping("/{date}")
    public PointsEnvelope delete(@PathVariable LocalDate date) {
        return PointsEnvelope.of(journal.delete(currentUser.require(), date));
    }
}
