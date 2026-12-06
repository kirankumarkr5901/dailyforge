package com.dailyforge.reminder.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import com.dailyforge.reminder.domain.Recurrence;
import com.dailyforge.reminder.domain.ReminderService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Reminders: things to do now and then, each with its own repeat rule and time. */
@RestController
@RequestMapping("/api/v1/reminders")
public class ReminderController {

    private final ReminderService reminders;
    private final CurrentUser currentUser;

    public ReminderController(ReminderService reminders, CurrentUser currentUser) {
        this.reminders = reminders;
        this.currentUser = currentUser;
    }

    public record ReminderRequest(
            @NotBlank @Size(max = 80) String title,
            @Size(max = 300) String notes,
            @NotNull Recurrence.Kind kind,
            Integer daysMask,
            Integer everyWeeks,
            Integer monthDay,
            Integer nth,
            Integer weekday,
            Integer yearMonth,
            LocalDate onDate,
            @NotNull LocalDate startDate,
            @NotNull LocalTime remindAt,
            @jakarta.validation.constraints.Min(0) @jakarta.validation.constraints.Max(20) Integer points) {

        ReminderService.Draft draft() {
            return new ReminderService.Draft(
                    title, notes,
                    new Recurrence(kind, daysMask, everyWeeks, monthDay, nth, weekday, yearMonth, onDate, startDate),
                    remindAt,
                    points);
        }
    }

    public record ReminderResponse(
            UUID id,
            String title,
            String notes,
            Recurrence.Kind kind,
            Integer daysMask,
            Integer everyWeeks,
            Integer monthDay,
            Integer nth,
            Integer weekday,
            Integer yearMonth,
            LocalDate onDate,
            LocalDate startDate,
            LocalTime remindAt,
            int points,
            String repeats,
            LocalDate dueOn,
            LocalDate dueSince,
            boolean overdue,
            boolean doneToday,
            LocalDate nextOn) {

        static ReminderResponse of(ReminderService.View v) {
            var r = v.reminder();
            var rule = r.rule();
            return new ReminderResponse(
                    r.id(), r.title(), r.notes(), rule.kind(), rule.daysMask(), rule.everyWeeks(), rule.monthDay(),
                    rule.nth(), rule.weekday(), rule.yearMonth(), rule.onDate(), rule.start(), r.remindAt(),
                    r.points(), v.repeats(), v.dueOn(), v.dueSince(), v.overdue(), v.doneToday(), v.nextOn());
        }

        static List<ReminderResponse> of(List<ReminderService.View> views) {
            return views.stream().map(ReminderResponse::of).toList();
        }
    }

    public record BoardResponse(LocalDate date, List<ReminderResponse> reminders) {
        static BoardResponse of(ReminderService.Board b) {
            return new BoardResponse(b.date(), ReminderResponse.of(b.reminders()));
        }
    }

    public record WriteResponse(BoardResponse board, PointsEnvelope points) {
        static WriteResponse of(ReminderService.Write w) {
            return new WriteResponse(BoardResponse.of(w.board()), PointsEnvelope.of(w.points()));
        }
    }

    @GetMapping
    public BoardResponse list() {
        return BoardResponse.of(reminders.list(currentUser.require()));
    }

    @PostMapping
    public BoardResponse create(@Valid @RequestBody ReminderRequest request) {
        return BoardResponse.of(reminders.create(currentUser.require(), request.draft()));
    }

    @PutMapping("/{id}")
    public BoardResponse update(@PathVariable UUID id, @Valid @RequestBody ReminderRequest request) {
        return BoardResponse.of(reminders.update(currentUser.require(), id, request.draft()));
    }

    @DeleteMapping("/{id}")
    public BoardResponse delete(@PathVariable UUID id) {
        return BoardResponse.of(reminders.delete(currentUser.require(), id));
    }

    @PostMapping("/{id}/done")
    public WriteResponse done(@PathVariable UUID id) {
        return WriteResponse.of(reminders.done(currentUser.require(), id));
    }

    @PostMapping("/{id}/skip")
    public WriteResponse skip(@PathVariable UUID id) {
        return WriteResponse.of(reminders.skip(currentUser.require(), id));
    }

    @DeleteMapping("/{id}/done")
    public WriteResponse undo(@PathVariable UUID id) {
        return WriteResponse.of(reminders.undo(currentUser.require(), id));
    }
}
