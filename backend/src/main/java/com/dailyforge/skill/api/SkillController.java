package com.dailyforge.skill.api;

import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.points.api.PointsDtos.PointsEnvelope;
import com.dailyforge.skill.domain.SkillCatalog;
import com.dailyforge.skill.domain.SkillPlanner;
import com.dailyforge.skill.domain.SkillService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Skill work: the three skills, their levels, and today's done marks. Nothing here is structural. */
@RestController
@RequestMapping("/api/v1/skills")
public class SkillController {

    private final SkillService skills;
    private final SkillPlanner planner;
    private final CurrentUser currentUser;

    public SkillController(SkillService skills, SkillPlanner planner, CurrentUser currentUser) {
        this.skills = skills;
        this.planner = planner;
        this.currentUser = currentUser;
    }

    public record MilestoneResponse(int number, String text, boolean done) {}

    public record LevelResponse(int number, String title, List<String> drills, String goal, List<MilestoneResponse> milestones) {}

    public record SkillResponse(
            String code,
            String name,
            String when,
            String safety,
            int level,
            boolean doneOnDate,
            int daysDone,
            List<LevelResponse> levels,
            boolean custom) {

        static SkillResponse of(SkillService.SkillState s) {
            SkillCatalog.Skill skill = s.skill();
            List<LevelResponse> levels = java.util.stream.IntStream.range(0, skill.levels().size())
                    .mapToObj(i -> {
                        SkillCatalog.Level l = skill.levels().get(i);
                        List<String> items = l.milestones() == null ? List.of() : l.milestones();
                        List<MilestoneResponse> milestones = java.util.stream.IntStream.range(0, items.size())
                                .mapToObj(m -> new MilestoneResponse(
                                        m + 1, items.get(m), s.ticked().contains((i + 1) + ":" + (m + 1))))
                                .toList();
                        return new LevelResponse(i + 1, l.title(), l.drills(), l.goal(), milestones);
                    })
                    .toList();
            return new SkillResponse(
                    skill.code(), skill.name(), skill.when(), skill.safety(), s.level(), s.doneOnDate(), s.daysDone(), levels,
                    s.custom());
        }
    }

    public record BoardResponse(LocalDate date, List<SkillResponse> skills) {
        static BoardResponse of(SkillService.Board board) {
            return new BoardResponse(board.date(), board.skills().stream().map(SkillResponse::of).toList());
        }
    }

    public record WriteResponse(BoardResponse board, PointsEnvelope points) {
        static WriteResponse of(SkillService.Write write) {
            return new WriteResponse(BoardResponse.of(write.board()), PointsEnvelope.of(write.points()));
        }
    }

    public record LevelRequest(@NotNull Integer level) {}

    public record DoneRequest(@NotNull LocalDate date) {}

    public record PlanRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 60) String skill) {}

    /** The AI writes a beginner-to-advanced plan for the named skill and adds it to the board. */
    @PostMapping("/ai")
    public BoardResponse plan(@Valid @RequestBody PlanRequest request) {
        return BoardResponse.of(planner.plan(currentUser.require(), request.skill()));
    }

    /** Ticks a milestone of a level, or unticks it. */
    @PostMapping("/{code}/levels/{level}/milestones/{item}/toggle")
    public BoardResponse toggleMilestone(@PathVariable String code, @PathVariable int level, @PathVariable int item) {
        return BoardResponse.of(skills.toggleMilestone(currentUser.require(), code, level, item));
    }

    /** {@code date} is optional: omitted means "today" in the user's own time zone. */
    @GetMapping
    public BoardResponse board(@RequestParam(required = false) LocalDate date) {
        UUID userId = currentUser.require();
        return BoardResponse.of(skills.board(userId, date != null ? date : skills.today(userId)));
    }

    @PutMapping("/{code}/level")
    public BoardResponse setLevel(@PathVariable String code, @Valid @RequestBody LevelRequest request) {
        return BoardResponse.of(skills.setLevel(currentUser.require(), code, request.level()));
    }

    @PostMapping("/{code}/done")
    public WriteResponse markDone(@PathVariable String code, @Valid @RequestBody DoneRequest request) {
        return WriteResponse.of(skills.markDone(currentUser.require(), code, request.date()));
    }

    @DeleteMapping("/{code}/done")
    public WriteResponse markNotDone(@PathVariable String code, @RequestParam LocalDate date) {
        return WriteResponse.of(skills.markNotDone(currentUser.require(), code, date));
    }

    /** Removes a skill the AI wrote (the built-in three can't be removed). */
    @org.springframework.web.bind.annotation.DeleteMapping("/{code}")
    public BoardResponse deleteCustom(@org.springframework.web.bind.annotation.PathVariable String code) {
        return BoardResponse.of(skills.deleteCustom(currentUser.require(), code));
    }
}
