package com.dailyforge.skill;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.identity.repo.UserSettingsRepository;
import com.dailyforge.skill.domain.SkillCatalog;
import com.dailyforge.skill.domain.SkillPlanner;
import com.dailyforge.skill.domain.SkillService;
import com.dailyforge.testsupport.TestUsers;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

/** AI skill plans: reading the AI's answer, and tracking a plan's milestones. No network. */
@SpringBootTest
@ActiveProfiles("test")
class SkillPlannerTest {

    @Autowired private SkillService skills;
    @Autowired private UserRepository users;
    @Autowired private UserSettingsRepository settings;

    private static String level(int n, String drills) {
        return "{\"title\":\"L" + n + "\",\"drills\":" + drills + ",\"milestones\":[\"M" + n + "a\",\"M" + n + "b\"],\"goal\":\"Next\"}";
    }

    @Test
    void aPlanKeepsUpToEightLevelsWithDrillsAndTheirMilestones() {
        String levels = String.join(",", IntStream.rangeClosed(1, 10)
                .mapToObj(n -> level(n, n == 2 ? "[]" : "[\"Practise · 10 min\"]"))
                .toList());
        var a = JsonMapper.builder().build().readTree(
                "{\"name\":\"\",\"when\":\"\",\"safety\":\"\",\"levels\":[" + levels + "]}");

        var plan = SkillPlanner.parse("Guitar", a);

        assertThat(plan.name()).isEqualTo("Guitar");
        assertThat(plan.when()).isNotBlank();
        assertThat(plan.levels()).hasSize(8);
        assertThat(plan.levels()).extracting(SkillCatalog.Level::title).doesNotContain("L2");
        assertThat(plan.levels().get(0).milestones()).containsExactly("M1a", "M1b");
    }

    @Test
    void tooFewUsableLevelsIsRefused() {
        var a = JsonMapper.builder().build().readTree(
                "{\"name\":\"X\",\"levels\":[" + level(1, "[\"a\"]") + "," + level(2, "[]") + "]}");
        assertThatThrownBy(() -> SkillPlanner.parse("X", a)).isInstanceOf(ApiException.class);
    }

    @Test
    void aFiveLevelPlanIsTrackedWithItsMilestones() {
        UUID user = TestUsers.create(users, settings);
        List<SkillCatalog.Level> levels = IntStream.rangeClosed(1, 5)
                .mapToObj(n -> new SkillCatalog.Level("L" + n, List.of("Drill"), "Next", List.of("First", "Second")))
                .toList();
        String code = skills.createCustom(user, "Guitar", "20 min a day", "", levels);

        skills.setLevel(user, code, 5);
        var board = skills.toggleMilestone(user, code, 5, 2);
        var guitar = board.skills().stream().filter(s -> s.skill().code().equals(code)).findFirst().orElseThrow();
        assertThat(guitar.level()).isEqualTo(5);
        assertThat(guitar.skill().levels()).hasSize(5);
        assertThat(guitar.skill().levels().get(4).milestones()).containsExactly("First", "Second");
        assertThat(guitar.ticked()).containsExactly("5:2");

        board = skills.toggleMilestone(user, code, 5, 2);
        guitar = board.skills().stream().filter(s -> s.skill().code().equals(code)).findFirst().orElseThrow();
        assertThat(guitar.ticked()).isEmpty();

        assertThatThrownBy(() -> skills.toggleMilestone(user, code, 5, 3)).isInstanceOf(ApiException.class);
    }
}
