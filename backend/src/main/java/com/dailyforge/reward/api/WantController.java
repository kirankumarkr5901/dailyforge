package com.dailyforge.reward.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.reward.domain.WantService;
import com.dailyforge.reward.domain.WantService.WantList;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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

/** The want list on Rewards. Everyday use, so none of it needs editing mode. Every call answers with the whole list. */
@RestController
@RequestMapping("/api/v1")
public class WantController {

    public record AddWantRequest(@NotNull String name, @NotNull Integer price) {}

    public record DecideRequest(@NotNull WantService.Choice choice, Integer points) {}

    private final WantService wants;
    private final CurrentUser currentUser;

    public WantController(WantService wants, CurrentUser currentUser) {
        this.wants = wants;
        this.currentUser = currentUser;
    }

    @GetMapping("/wants")
    public WantList list() {
        return wants.list(currentUser.require());
    }

    @PostMapping("/wants")
    @ResponseStatus(HttpStatus.CREATED)
    public WantList add(@Valid @RequestBody AddWantRequest request) {
        return wants.add(currentUser.require(), request.name(), request.price());
    }

    @PostMapping("/wants/{id}/decision")
    public WantList decide(@PathVariable UUID id, @Valid @RequestBody DecideRequest request) {
        return wants.decide(currentUser.require(), id, request.choice(), request.points());
    }

    @PostMapping("/wants/{id}/reopen")
    public WantList reopen(@PathVariable UUID id) {
        return wants.reopen(currentUser.require(), id);
    }

    @DeleteMapping("/wants/{id}")
    public WantList delete(@PathVariable UUID id) {
        return wants.delete(currentUser.require(), id);
    }
}
