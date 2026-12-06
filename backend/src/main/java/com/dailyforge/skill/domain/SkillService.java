package com.dailyforge.skill.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.AwardCommand;
import com.dailyforge.points.domain.PointsCategory;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsRuleConfigService;
import com.dailyforge.points.domain.PointsService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Skill work: which level each skill is at, and which days its block was done.
 *
 * <p>Marking a block done pays {@code SKILL_BLOCK} points once per skill per day, as a
 * source-tracked award on that day's log row; unmarking deletes the row and reverses
 * exactly that award. Changing level is progress, not structure, so it needs no
 * "Enable edit". Two small tables, so plain JDBC.
 */
@Service
public class SkillService {

    static final String SOURCE_TYPE = "SKILL_LOG";
    static final String RULE_CODE = "SKILL_BLOCK";

    private final JdbcTemplate jdbc;
    private final PointsService points;
    private final PointsRuleConfigService ruleConfigs;
    private final DayService dayService;
    private final IdentityService identity;

    private final tools.jackson.databind.ObjectMapper json;

    public SkillService(
            JdbcTemplate jdbc,
            PointsService points,
            PointsRuleConfigService ruleConfigs,
            DayService dayService,
            IdentityService identity,
            tools.jackson.databind.ObjectMapper json) {
        this.json = json;
        this.jdbc = jdbc;
        this.points = points;
        this.ruleConfigs = ruleConfigs;
        this.dayService = dayService;
        this.identity = identity;
    }

    /**
     * One skill as the screen shows it: the catalogue entry plus this user's state on
     * {@code date}. {@code custom}: written by the AI for this user, not one of the
     * built-in three. {@code ticked}: milestones done, as "level:item" (both 1-based).
     */
    public record SkillState(
            SkillCatalog.Skill skill, int level, boolean doneOnDate, int daysDone, boolean custom, java.util.Set<String> ticked) {}

    /** The goal planner's skills have three levels, like the built-in ones. */
    public static final int CUSTOM_LEVELS = 3;

    /** A skill the AI writes has 3 to 8 levels (skill_progress allows 1-8). */
    public static final int MIN_LEVELS = 3;
    public static final int MAX_LEVELS = 8;

    /** The built-in skills this user hasn't removed, then their own. */
    public List<SkillCatalog.Skill> skillsFor(UUID userId) {
        List<String> removed = jdbc.queryForList(
                "SELECT code FROM removed_builtin WHERE user_id = ? AND kind = 'SKILL'", String.class, userId);
        List<SkillCatalog.Skill> all = new java.util.ArrayList<>(
                SkillCatalog.SKILLS.stream().filter(s -> !removed.contains(s.code())).toList());
        all.addAll(customSkills(userId));
        return all;
    }

    private List<SkillCatalog.Skill> customSkills(UUID userId) {
        return jdbc.query(
                "SELECT code, name, when_text, safety, levels_json FROM custom_skill WHERE user_id = ? ORDER BY created_at",
                (rs, i) -> new SkillCatalog.Skill(
                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), readLevels(rs.getString(5))),
                userId);
    }

    private List<SkillCatalog.Level> readLevels(String levelsJson) {
        List<SkillCatalog.Level> levels = new java.util.ArrayList<>();
        for (tools.jackson.databind.JsonNode l : json.readTree(levelsJson)) {
            List<String> drills = new java.util.ArrayList<>();
            l.path("drills").forEach(d -> drills.add(d.asString("")));
            List<String> milestones = new java.util.ArrayList<>();
            l.path("milestones").forEach(m -> milestones.add(m.asString("")));
            levels.add(new SkillCatalog.Level(l.path("title").asString(""), drills, l.path("goal").asString(""), milestones));
        }
        return levels;
    }

    /** Adds a skill the AI wrote; returns its code. */
    @Transactional
    public String createCustom(UUID userId, String name, String when, String safety, List<SkillCatalog.Level> levels) {
        if (levels == null || levels.size() < MIN_LEVELS || levels.size() > MAX_LEVELS) {
            throw ApiException.outOfRange("levels", "A skill has " + MIN_LEVELS + " to " + MAX_LEVELS + " levels.");
        }
        String code = "C" + UUID.randomUUID().toString().replace("-", "").substring(0, 11).toUpperCase(java.util.Locale.ROOT);
        List<java.util.Map<String, Object>> stored = levels.stream()
                .map(l -> java.util.Map.<String, Object>of(
                        "title", l.title(), "drills", l.drills(), "goal", l.goal(),
                        "milestones", l.milestones() == null ? List.of() : l.milestones()))
                .toList();
        jdbc.update(
                "INSERT INTO custom_skill (id, user_id, code, name, when_text, safety, levels_json, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), userId, code, trim(name, 60), trim(when, 120),
                safety == null || safety.isBlank() ? null : trim(safety, 300),
                json.writeValueAsString(stored), Timestamp.from(Instant.now()));
        return code;
    }

    /**
     * Removes a skill for good, built-in or the user's own (owner request): its level,
     * ticked milestones and days done go with it. Points already paid stay.
     */
    @Transactional
    public Board delete(UUID userId, String code) {
        requireSkill(userId, code);
        if (SkillCatalog.find(code).isPresent()) {
            jdbc.update(
                    "INSERT INTO removed_builtin (user_id, kind, code, removed_at) VALUES (?, 'SKILL', ?, ?)",
                    userId, code, Timestamp.from(Instant.now()));
        } else {
            jdbc.update("DELETE FROM custom_skill WHERE user_id = ? AND code = ?", userId, code);
        }
        jdbc.update("DELETE FROM skill_log WHERE user_id = ? AND skill_code = ?", userId, code);
        jdbc.update("DELETE FROM skill_progress WHERE user_id = ? AND skill_code = ?", userId, code);
        jdbc.update("DELETE FROM skill_milestone_done WHERE user_id = ? AND skill_code = ?", userId, code);
        return board(userId, today(userId));
    }

    /** Ticks a level's milestone, or unticks it if it was ticked. Progress, so no points. */
    @Transactional
    public Board toggleMilestone(UUID userId, String code, int level, int item) {
        SkillCatalog.Skill skill = requireSkill(userId, code);
        if (level < 1 || level > skill.levels().size()) {
            throw ApiException.notFound("That level");
        }
        List<String> milestones = skill.levels().get(level - 1).milestones();
        if (item < 1 || milestones == null || item > milestones.size()) {
            throw ApiException.notFound("That milestone");
        }
        int removed = jdbc.update(
                "DELETE FROM skill_milestone_done WHERE user_id = ? AND skill_code = ? AND level = ? AND item = ?",
                userId, code, level, item);
        if (removed == 0) {
            jdbc.update(
                    "INSERT INTO skill_milestone_done (user_id, skill_code, level, item, done_on) VALUES (?, ?, ?, ?, ?)",
                    userId, code, level, item, today(userId));
        }
        return board(userId, today(userId));
    }

    private static String trim(String s, int max) {
        String t = s == null ? "" : s.strip();
        return t.length() > max ? t.substring(0, max).strip() : t;
    }

    public record Board(LocalDate date, List<SkillState> skills) {}

    public record Write(Board board, PointsResult points) {}

    public LocalDate today(UUID userId) {
        return dayService.today(zoneOf(userId));
    }

    @Transactional(readOnly = true)
    public Board board(UUID userId, LocalDate date) {
        Map<String, Integer> levels = new HashMap<>();
        jdbc.query(
                "SELECT skill_code, level FROM skill_progress WHERE user_id = ?",
                rs -> {
                    levels.put(rs.getString(1), rs.getInt(2));
                },
                userId);
        Map<String, Integer> totals = new HashMap<>();
        jdbc.query(
                "SELECT skill_code, COUNT(*) FROM skill_log WHERE user_id = ? GROUP BY skill_code",
                rs -> {
                    totals.put(rs.getString(1), rs.getInt(2));
                },
                userId);
        List<String> doneToday = jdbc.queryForList(
                "SELECT skill_code FROM skill_log WHERE user_id = ? AND occurred_on = ?", String.class, userId, date);
        Map<String, java.util.Set<String>> ticked = new HashMap<>();
        jdbc.query(
                "SELECT skill_code, level, item FROM skill_milestone_done WHERE user_id = ?",
                rs -> {
                    ticked.computeIfAbsent(rs.getString(1), k -> new java.util.HashSet<>())
                            .add(rs.getInt(2) + ":" + rs.getInt(3));
                },
                userId);
        List<SkillState> skills = skillsFor(userId).stream()
                .map(s -> new SkillState(
                        s,
                        levels.getOrDefault(s.code(), 1),
                        doneToday.contains(s.code()),
                        totals.getOrDefault(s.code(), 0),
                        SkillCatalog.find(s.code()).isEmpty(),
                        ticked.getOrDefault(s.code(), java.util.Set.of())))
                .toList();
        return new Board(date, skills);
    }

    @Transactional
    public Board setLevel(UUID userId, String code, int level) {
        SkillCatalog.Skill skill = requireSkill(userId, code);
        if (level < 1 || level > skill.levels().size()) {
            throw ApiException.outOfRange("level", "Pick a level between 1 and " + skill.levels().size() + ".");
        }
        jdbc.update("DELETE FROM skill_progress WHERE user_id = ? AND skill_code = ?", userId, code);
        jdbc.update(
                "INSERT INTO skill_progress (user_id, skill_code, level, updated_at) VALUES (?, ?, ?, ?)",
                userId,
                code,
                level,
                Timestamp.from(Instant.now()));
        return board(userId, today(userId));
    }

    /** Marks the skill block done on {@code date}. Doing it twice is harmless: one row, one award. */
    @Transactional
    public Write markDone(UUID userId, String code, LocalDate date) {
        SkillCatalog.Skill skill = requireSkill(userId, code);
        requireEditableDate(userId, date);
        UUID existing = logIdFor(userId, code, date);
        if (existing != null) {
            return new Write(board(userId, date), zeroResult(userId));
        }
        int level = board(userId, date).skills().stream()
                .filter(s -> s.skill().code().equals(code))
                .findFirst()
                .map(SkillState::level)
                .orElse(1);
        UUID logId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO skill_log (id, user_id, skill_code, occurred_on, level, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                logId,
                userId,
                code,
                date,
                level,
                Timestamp.from(Instant.now()));

        var config = ruleConfigs.getSystemDefault(RULE_CODE);
        int amount = config.enabled() ? config.getInt("points") : 0;
        PointsResult paid = amount <= 0
                ? zeroResult(userId)
                : points.award(new AwardCommand(
                        userId,
                        date,
                        PointsCategory.WORKOUT,
                        RULE_CODE,
                        amount,
                        SOURCE_TYPE,
                        logId,
                        "Skill block: " + skill.name(),
                        "skill-log:" + logId));
        return new Write(board(userId, date), paid);
    }

    /** Takes the mark back, and with it the points it paid. */
    @Transactional
    public Write markNotDone(UUID userId, String code, LocalDate date) {
        requireSkill(userId, code);
        requireEditableDate(userId, date);
        UUID logId = logIdFor(userId, code, date);
        if (logId == null) {
            return new Write(board(userId, date), zeroResult(userId));
        }
        int before = points.snapshot(userId, zoneOf(userId)).total();
        points.reverseBySource(SOURCE_TYPE, logId, "Skill block unmarked");
        jdbc.update("DELETE FROM skill_log WHERE id = ?", logId);
        int after = points.snapshot(userId, zoneOf(userId)).total();
        return new Write(board(userId, date), new PointsResult(List.of(), after - before, after, List.of()));
    }

    private UUID logIdFor(UUID userId, String code, LocalDate date) {
        List<UUID> ids = jdbc.queryForList(
                "SELECT id FROM skill_log WHERE user_id = ? AND skill_code = ? AND occurred_on = ?",
                UUID.class,
                userId,
                code,
                date);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private SkillCatalog.Skill requireSkill(UUID userId, String code) {
        return skillsFor(userId).stream()
                .filter(s -> s.code().equals(code))
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("That skill"));
    }

    private PointsResult zeroResult(UUID userId) {
        return new PointsResult(List.of(), 0, points.snapshot(userId, zoneOf(userId)).total(), List.of());
    }

    private ZoneId zoneOf(UUID userId) {
        return dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
    }

    private void requireEditableDate(UUID userId, LocalDate date) {
        int generalDays = ruleConfigs.getSystemDefault("EDIT_WINDOW").getInt("generalDays");
        if (!dayService.isWithinEditWindow(date, zoneOf(userId), generalDays)) {
            throw new ApiException(ErrorCode.ENTRY_LOCKED, HttpStatus.FORBIDDEN, "This day can no longer be changed.");
        }
    }
}
