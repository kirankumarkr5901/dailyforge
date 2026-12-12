package com.dailyforge.journal.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.journal.domain.LetterService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Letters to future you (fun idea 7). */
@RestController
@RequestMapping("/api/v1/letters")
public class LetterController {

    public record WriteRequest(@NotNull String body, @NotNull LocalDate openOn) {}

    private final LetterService letters;
    private final CurrentUser currentUser;

    public LetterController(LetterService letters, CurrentUser currentUser) {
        this.letters = letters;
        this.currentUser = currentUser;
    }

    @GetMapping
    public List<LetterService.Letter> list() {
        return letters.list(currentUser.require());
    }

    @GetMapping("/ready")
    public List<LetterService.Letter> ready() {
        return letters.ready(currentUser.require());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LetterService.Letter write(@Valid @RequestBody WriteRequest request) {
        return letters.write(currentUser.require(), request.body(), request.openOn());
    }

    @PostMapping("/{id}/open")
    public LetterService.Letter open(@PathVariable UUID id) {
        return letters.open(currentUser.require(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        letters.delete(currentUser.require(), id);
    }
}
