package com.dailyforge.forge.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import com.dailyforge.common.time.DayService;
import com.dailyforge.forge.domain.ForgeProgressCalculator.Progress;
import com.dailyforge.forge.domain.ForgeProgressCalculator.QuestFact;
import com.dailyforge.forge.repo.ForgeProgramRepository;
import com.dailyforge.forge.repo.ForgeQuestRepository;
import com.dailyforge.forge.repo.ForgeQuestTemplateRepository;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.points.domain.PointsResult;
import com.dailyforge.points.domain.PointsService;
import com.dailyforge.points.domain.ReconcileScope;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Forge 66: start a program from the questionnaire, mark today's quests, read progress.
 *
 * Kept apart from the rest of the app on purpose (owner request): nothing here reads
 * habits, workouts or runs, and the only thing it writes outside its own tables is the
 * points a completed quest pays, through {@link PointsService}.
 */
@Service
public class ForgeService {

    private final ForgeProgramRepository programs;
    private final ForgeQuestRepository quests;
    private final ForgeQuestTemplateRepository templates;
    private final ForgeSettingsProvider settingsProvider;
    private final PointsService points;
    private final DayService dayService;
    private final IdentityService identity;
    private final ObjectMapper objectMapper;
    private final ForgeAiPlanner ai;
    private final ForgeBossService bosses;
    private final ForgeBackground background;

    /** For the row lock that keeps two planners off the same days. */
    @PersistenceContext
    private EntityManager entityManager;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ForgeService.class);

    private final com.dailyforge.spend.domain.FrozenDays frozenDays;

    public ForgeService(
            ForgeProgramRepository programs,
            ForgeQuestRepository quests,
            ForgeQuestTemplateRepository templates,
            ForgeSettingsProvider settingsProvider,
            PointsService points,
            DayService dayService,
            IdentityService identity,
            ObjectMapper objectMapper,
            ForgeAiPlanner ai,
            ForgeBossService bosses,
            ForgeBackground background,
            com.dailyforge.spend.domain.FrozenDays frozenDays) {
        this.frozenDays = frozenDays;
        this.background = background;
        this.programs = programs;
        this.quests = quests;
        this.templates = templates;
        this.settingsProvider = settingsProvider;
        this.points = points;
        this.dayService = dayService;
        this.identity = identity;
        this.objectMapper = objectMapper;
        this.ai = ai;
        this.bosses = bosses;
    }

    /** Everything the Forge 66 screen shows, in one read. */
    public record Overview(
            LocalDate today,
            ForgeSettings settings,
            Optional<ForgeProgram> activeProgram,
            Optional<ForgeProgram> lastFinishedProgram,
            List<ForgeQuest> todaysQuests,
            Map<String, ForgeQuestTemplate> templatesByCode,
            Progress progress,
            /** This week's boss fight, if the running program has one. */
            Optional<ForgeBossService.Fight> boss) {}

    /** A quest mark or unmark: the new state, plus what it changed. */
    public record QuestChange(Overview overview, PointsResult points, int levelBefore, boolean dayCompleted) {}

    @Transactional
    public Overview overview(UUID userId) {
        LocalDate today = todayFor(userId);
        settle(userId, today);
        return buildOverview(userId, today);
    }

    @Transactional
    public Overview start(UUID userId, Map<String, List<String>> answers, ForgeMode mode) {
        if (mode == null) {
            throw ApiException.outOfRange("mode", "Choose Normal or Hard mode.");
        }
        LocalDate today = todayFor(userId);
        settle(userId, today);
        if (programs.findFirstByUserIdAndStatus(userId, ForgeProgramStatus.ACTIVE).isPresent()) {
            throw alreadyRunning();
        }

        ForgeSettings settings = settingsProvider.current();
        Map<ForgeArea, Integer> scores = ForgeQuestionnaire.score(answers);
        List<ForgeArea> focus = ForgeQuestionnaire.focusAreas(scores, settings.focusAreas());

        ForgeProgram program =
                ForgeProgram.start(userId, today, settings.lengthDays(), mode, focus, objectMapper.writeValueAsString(answers));
        try {
            programs.saveAndFlush(program);
        } catch (DataIntegrityViolationException raced) {
            // A second start from another device landed first; the unique active marker
            // is what caught it.
            throw alreadyRunning();
        }

        planQuests(program, today, settings, scores);
        bosses.settle(userId, program, today, progressFor(userId, today, settings).stats());

        return buildOverview(userId, today);
    }

    /**
     * Starts a program from the AI interview: the AI writes the person's profile, focus
     * areas, phases and first week; later weeks are written as the program runs.
     */
    @Transactional
    public Overview startAi(UUID userId, List<ForgeAiPlanner.Turn> turns, ForgeMode mode) {
        if (mode == null) {
            throw ApiException.outOfRange("mode", "Choose Normal or Hard mode.");
        }
        LocalDate today = todayFor(userId);
        settle(userId, today);
        if (programs.findFirstByUserIdAndStatus(userId, ForgeProgramStatus.ACTIVE).isPresent()) {
            throw alreadyRunning();
        }
        ForgeSettings settings = settingsProvider.current();
        ForgeAiPlanner.Plan plan = ai.buildPlan(userId, turns, settings, mode);

        ForgeProgram program = ForgeProgram.start(userId, today, settings.lengthDays(), mode, plan.focusAreas(), "{}");
        program.makeAi(plan.profile().isBlank() ? "(no profile)" : plan.profile(), plan.outline());
        try {
            // A new entity with its own id is merged: carry on with the managed copy.
            program = programs.saveAndFlush(program);
        } catch (DataIntegrityViolationException raced) {
            throw alreadyRunning();
        }
        saveDays(program, today, 1, Math.min(ForgeAiPlanner.WEEK, settings.lengthDays()), plan.days(), settings);
        bosses.settle(userId, program, today, progressFor(userId, today, settings).stats());
        return buildOverview(userId, today);
    }

    /** The AI starts on the next week this many days before the planned ones run out. */
    static final int PLAN_AHEAD_DAYS = 2;

    /**
     * An AI program always has today and tomorrow planned. The AI writes each next week in
     * the background a couple of days ahead, re-tuned from what was done; the screen never
     * waits for it. If it hasn't landed by the time a day is needed (AI slow, blocked or
     * failing), last week's quests repeat, so a day is never left empty.
     */
    private void ensurePlanned(UUID userId, LocalDate today) {
        ForgeProgram program = programs.findFirstByUserIdAndStatus(userId, ForgeProgramStatus.ACTIVE)
                .filter(ForgeProgram::isAi)
                .orElse(null);
        if (program == null) {
            return;
        }
        // Home and the Forge screen load together: without the lock both could see the
        // same days unplanned and both fill them, doubling a day's quests.
        entityManager.refresh(program, LockModeType.PESSIMISTIC_WRITE);
        trimToCap(program, today, settingsProvider.current());
        LocalDate planned = program.getPlannedThrough();
        LocalDate needed = today.plusDays(1).isAfter(program.getEndDate()) ? program.getEndDate() : today.plusDays(1);
        if (planned == null || planned.isBefore(needed)) {
            LocalDate from = planned == null || planned.isBefore(today) ? today : planned.plusDays(1);
            if (from.isBefore(program.getStartDate())) {
                from = program.getStartDate();
            }
            int firstDay = (int) (from.toEpochDay() - program.getStartDate().toEpochDay()) + 1;
            int days = (int) Math.min(ForgeAiPlanner.WEEK, program.getEndDate().toEpochDay() - from.toEpochDay() + 1);
            if (days > 0) {
                saveDays(program, from, firstDay, days, repeatLastWeek(program, from, days),
                        settingsProvider.current());
                planned = program.getPlannedThrough();
            }
        }
        if (planned != null && planned.isBefore(program.getEndDate())
                && !planned.isAfter(today.plusDays(PLAN_AHEAD_DAYS)) && ai.available(userId)) {
            UUID programId = program.getId();
            background.submit("plan:" + userId, () -> planNextWeek(userId, programId, today));
        }
    }

    /** The background half: the AI's next week, from the day after the planned ones. */
    private void planNextWeek(UUID userId, UUID programId, LocalDate today) {
        ForgeProgram program = programs.findById(programId).filter(ForgeProgram::isActive).orElse(null);
        if (program == null || program.getPlannedThrough() == null) {
            return;
        }
        LocalDate from = program.getPlannedThrough().plusDays(1);
        int days = (int) Math.min(ForgeAiPlanner.WEEK, program.getEndDate().toEpochDay() - from.toEpochDay() + 1);
        if (days <= 0) {
            return;
        }
        int firstDay = (int) (from.toEpochDay() - program.getStartDate().toEpochDay()) + 1;
        ForgeSettings settings = settingsProvider.current();
        List<ForgeQuest> recent = quests.findAllByUserIdOrderByQuestDateAsc(userId).stream()
                .filter(q -> !q.getQuestDate().isBefore(today.minusDays(14)) && q.getQuestDate().isBefore(today))
                .toList();
        Map<String, ForgeQuestTemplate> byCode = templatesByCode();
        List<String> history = recent.stream()
                .map(q -> q.getQuestDate() + " " + titleOf(byCode, q) + ": " + (q.isDone() ? "done" : "missed"))
                .toList();
        List<ForgeAiPlanner.DayPlan> plan =
                ai.nextWeek(userId, program, firstDay, days, history.isEmpty() ? List.of("(nothing yet)") : history, settings);
        // Only if nothing else planned those days meanwhile (the repeat fallback, say).
        ForgeProgram now = programs.findById(programId).orElse(null);
        if (plan.isEmpty() || now == null) {
            return;
        }
        entityManager.refresh(now, LockModeType.PESSIMISTIC_WRITE);
        if (!from.minusDays(1).equals(now.getPlannedThrough())) {
            return;
        }
        saveDays(now, from, firstDay, days, plan, settings);
    }

    /**
     * The fallback: each new day gets this program's quests of the same weekday a week
     * before. Only this program's: quests an ended or restarted run had planned ahead fall
     * on the same dates, and copying those too is what doubled days (owner report: 9 to
     * 12 quests a day).
     */
    private List<ForgeAiPlanner.DayPlan> repeatLastWeek(ForgeProgram program, LocalDate from, int days) {
        List<ForgeQuest> custom = quests.findAllByUserIdOrderByQuestDateAsc(program.getUserId()).stream()
                .filter(ForgeQuest::isCustom)
                .toList();
        Map<LocalDate, List<ForgeQuest>> byDay = custom.stream()
                .filter(q -> q.getProgramId().equals(program.getId()))
                .collect(Collectors.groupingBy(ForgeQuest::getQuestDate));
        List<ForgeAiPlanner.DayPlan> out = new java.util.ArrayList<>();
        for (int i = 0; i < days; i++) {
            LocalDate source = from.plusDays(i).minusDays(ForgeAiPlanner.WEEK);
            for (int back = 0; back < 4 && !byDay.containsKey(source); back++) {
                source = source.minusDays(ForgeAiPlanner.WEEK);
            }
            LocalDate before = from.plusDays(i);
            List<ForgeQuest> same = byDay.getOrDefault(source, List.of());
            if (same.isEmpty()) {
                // No such weekday yet (a run restarted in its first week): this run's latest day.
                same = byDay.entrySet().stream()
                        .filter(e -> e.getKey().isBefore(before))
                        .max(Map.Entry.comparingByKey())
                        .map(Map.Entry::getValue)
                        .orElse(List.of());
            }
            if (same.isEmpty()) {
                // Nothing of its own yet: one day of the run before it, never several mixed.
                same = custom.stream()
                        .filter(q -> !q.getProgramId().equals(program.getId()) && q.getQuestDate().isBefore(before))
                        .collect(Collectors.groupingBy(q -> q.getQuestDate() + "|" + q.getProgramId()))
                        .entrySet().stream()
                        .max(Map.Entry.comparingByKey())
                        .map(Map.Entry::getValue)
                        .orElse(List.of());
            }
            if (!same.isEmpty()) {
                out.add(new ForgeAiPlanner.DayPlan(i, same.stream()
                        .map(q -> new ForgeAiPlanner.QuestDraft(q.getTitle(), q.getDescription(), q.getArea(), q.getTier()))
                        .toList()));
            }
        }
        return out;
    }

    /**
     * Today and later never hold more quests than the day allows (3, 4 or 5 by phase).
     * Clears what the doubling left: only quests not done go, so nothing that earned XP or
     * points is removed.
     */
    private void trimToCap(ForgeProgram program, LocalDate today, ForgeSettings settings) {
        Map<LocalDate, List<ForgeQuest>> byDay = quests.findAllByUserIdOrderByQuestDateAsc(program.getUserId()).stream()
                .filter(q -> q.getProgramId().equals(program.getId()) && !q.getQuestDate().isBefore(today))
                .collect(Collectors.groupingBy(ForgeQuest::getQuestDate));
        List<ForgeQuest> extra = new java.util.ArrayList<>();
        for (List<ForgeQuest> day : byDay.values()) {
            int cap = settings.questsOnDay(day.get(0).getDayNumber());
            List<ForgeQuest> undone = day.stream().filter(q -> !q.isDone()).toList();
            int keepUndone = Math.max(0, cap - (day.size() - undone.size()));
            extra.addAll(undone.subList(Math.min(keepUndone, undone.size()), undone.size()));
        }
        if (!extra.isEmpty()) {
            quests.deleteAll(extra);
            quests.flush();
        }
    }

    private void saveDays(
            ForgeProgram program, LocalDate from, int firstDay, int days, List<ForgeAiPlanner.DayPlan> plan, ForgeSettings settings) {
        List<ForgeQuest> rows = new java.util.ArrayList<>();
        for (ForgeAiPlanner.DayPlan day : plan) {
            if (day.offset() < 0 || day.offset() >= days) {
                continue;
            }
            // Never past the day's count, and never a title the day already has.
            LocalDate date = from.plusDays(day.offset());
            List<ForgeQuest> existing = quests.findAllByProgramIdAndQuestDate(program.getId(), date);
            java.util.Set<String> titles = new java.util.HashSet<>();
            existing.forEach(q -> titles.add(String.valueOf(q.getTitle()).toLowerCase(java.util.Locale.ROOT)));
            int room = settings.questsOnDay(firstDay + day.offset()) - existing.size();
            for (ForgeAiPlanner.QuestDraft q : day.quests()) {
                if (room <= 0 || !titles.add(q.title().toLowerCase(java.util.Locale.ROOT))) {
                    continue;
                }
                room--;
                rows.add(ForgeQuest.custom(
                        program.getId(), program.getUserId(), from.plusDays(day.offset()), firstDay + day.offset(),
                        q.title(), q.description(), q.area(), q.tier(), ForgeAiPlanner.xpFor(q.tier(), program.getMode(), settings)));
            }
        }
        quests.saveAll(rows);
        program.setPlannedThrough(from.plusDays(days - 1L));
        programs.saveAndFlush(program);
    }

    private static String titleOf(Map<String, ForgeQuestTemplate> byCode, ForgeQuest q) {
        if (q.isCustom()) {
            return q.getTitle();
        }
        ForgeQuestTemplate t = byCode.get(q.getTemplateCode());
        return t == null ? "Quest" : t.getTitle();
    }

    /** Ends the running program from today. Closed days keep their history and XP. */
    @Transactional
    public Overview abandon(UUID userId) {
        LocalDate today = todayFor(userId);
        settle(userId, today);
        ForgeProgram program =
                programs.findFirstByUserIdAndStatus(userId, ForgeProgramStatus.ACTIVE)
                        .orElseThrow(() -> ApiException.notFound("A running program"));
        program.abandon(today);
        programs.save(program);
        return buildOverview(userId, today);
    }

    @Transactional
    public QuestChange markDone(UUID userId, UUID questId) {
        return change(userId, questId, true);
    }

    @Transactional
    public QuestChange markNotDone(UUID userId, UUID questId) {
        return change(userId, questId, false);
    }

    private QuestChange change(UUID userId, UUID questId, boolean done) {
        LocalDate today = todayFor(userId);
        settle(userId, today);

        ForgeQuest quest = quests.findByIdAndUserId(questId, userId).orElseThrow(() -> ApiException.notFound("That quest"));
        ForgeProgram program = programs.findById(quest.getProgramId()).orElseThrow(() -> ApiException.notFound("That quest"));
        if (!program.isActive() || !quest.getQuestDate().equals(today)) {
            throw new ApiException(ErrorCode.ENTRY_LOCKED, HttpStatus.FORBIDDEN, "Only today's quests can be changed.");
        }

        ForgeSettings settings = settingsProvider.current();
        Progress before = progressFor(userId, today, settings);
        boolean dayWasComplete = isDayComplete(program.getId(), today);

        // Already in the requested state: a replay, not an error — the reconcile below
        // then finds nothing to change and returns a zero delta.
        if (done && !quest.isDone()) {
            quest.markDone(Instant.now());
        } else if (!done && quest.isDone()) {
            quest.markNotDone();
        }
        quests.saveAndFlush(quest);

        PointsResult paid = points.reconcile(userId, new ReconcileScope.ForgeQuest(quest.getId()));
        PointsResult bossPaid = bosses.evaluate(userId, program, today);
        if (bossPaid != null) {
            paid = PointsResult.combine(List.of(paid, bossPaid));
        }
        boolean dayCompleted = !dayWasComplete && isDayComplete(program.getId(), today);

        return new QuestChange(buildOverview(userId, today), paid, before.level().level(), dayCompleted);
    }

    private boolean isDayComplete(UUID programId, LocalDate day) {
        List<ForgeQuest> dayQuests = quests.findAllByProgramIdAndQuestDate(programId, day);
        return !dayQuests.isEmpty() && dayQuests.stream().allMatch(ForgeQuest::isDone);
    }

    /**
     * Hard mode: the first closed day that was missed or left partial ends the run, and a
     * new run starts at day 1 today, with the same focus areas and a freshly shuffled
     * plan. Lazy, like {@link #closeIfFinished}: a day that failed while the app was
     * closed is settled on the next read. Quests already done keep their XP and points,
     * because their rows (and the ledger entries they paid) are left as they are.
     */
    private void restartIfHardModeFailed(UUID userId, LocalDate today) {
        ForgeProgram program = programs.findFirstByUserIdAndStatus(userId, ForgeProgramStatus.ACTIVE)
                .filter(p -> p.getMode() == ForgeMode.HARD)
                .orElse(null);
        if (program == null) {
            return;
        }
        LocalDate lastClosed = today.minusDays(1).isBefore(program.getEndDate()) ? today.minusDays(1) : program.getEndDate();
        Map<LocalDate, List<ForgeQuest>> byDay = quests.findAllByUserIdOrderByQuestDateAsc(userId).stream()
                .filter(q -> q.getProgramId().equals(program.getId()))
                .collect(Collectors.groupingBy(ForgeQuest::getQuestDate));
        LocalDate failedDay = null;
        for (LocalDate d = program.getStartDate(); !d.isAfter(lastClosed); d = d.plusDays(1)) {
            List<ForgeQuest> dayQuests = byDay.getOrDefault(d, List.of());
            if (!dayQuests.isEmpty() && !dayQuests.stream().allMatch(ForgeQuest::isDone)) {
                failedDay = d;
                break;
            }
        }
        if (failedDay == null) {
            return;
        }

        program.restartAfter(failedDay);
        programs.saveAndFlush(program);
        // The old run's days after the failure will never be played. Only quests still
        // undone are removed, so nothing that earned XP or points is ever deleted.
        LocalDate ended = failedDay;
        quests.deleteAll(byDay.entrySet().stream()
                .filter(e -> e.getKey().isAfter(ended))
                .flatMap(e -> e.getValue().stream())
                .filter(q -> !q.isDone())
                .toList());
        quests.flush();

        ForgeSettings settings = settingsProvider.current();
        ForgeProgram next = ForgeProgram.start(
                userId, today, settings.lengthDays(), ForgeMode.HARD, program.getFocusAreas(), program.getAnswersJson());
        if (program.isAi()) {
            // The same person and plan; the next week is written (re-tuned) by ensurePlanned.
            // An AI program has no questionnaire answers, so it must never be scored: doing
            // that failed every load of the screen once a Hard AI run missed a day.
            next.makeAi(program.getAiProfile(), program.getAiOutline());
            programs.saveAndFlush(next);
            return;
        }
        Map<ForgeArea, Integer> scores = ForgeQuestionnaire.score(readAnswers(program.getAnswersJson()));
        programs.saveAndFlush(next);
        planQuests(next, today, settings, scores);
    }

    @SuppressWarnings("unchecked")
    private Map<String, List<String>> readAnswers(String json) {
        return objectMapper.readValue(json, Map.class);
    }

    /** Every quest of a new run, generated from a seed of its own id so each run is shuffled anew. */
    private void planQuests(ForgeProgram program, LocalDate startDate, ForgeSettings settings, Map<ForgeArea, Integer> scores) {
        long seed = program.getId().getMostSignificantBits() ^ program.getId().getLeastSignificantBits();
        List<ForgeQuest> planned =
                PlanGenerator.generate(
                                seed, startDate, settings, program.getMode(), program.getFocusAreas(), scores, templates.findAll())
                        .stream()
                        .map(p -> ForgeQuest.planned(program.getId(), program.getUserId(), p.date(), p.dayNumber(), p.templateCode(), p.xp()))
                        .toList();
        quests.saveAll(planned);
    }

    /** Settles everything that happened while nobody was looking: a Hard mode restart, then a finished run. */
    private void settle(UUID userId, LocalDate today) {
        restartIfHardModeFailed(userId, today);
        closeIfFinished(userId, today);
        ensurePlanned(userId, today);
        programs.findFirstByUserIdAndStatus(userId, ForgeProgramStatus.ACTIVE).ifPresent(p -> bosses.settle(
                userId, p, today, progressFor(userId, today, settingsProvider.current()).stats()));
    }

    /** Marks a program whose last day has passed as completed. Lazy — no job needed. */
    private void closeIfFinished(UUID userId, LocalDate today) {
        programs.findFirstByUserIdAndStatus(userId, ForgeProgramStatus.ACTIVE)
                .filter(p -> today.isAfter(p.getEndDate()))
                .ifPresent(
                        p -> {
                            p.complete();
                            programs.saveAndFlush(p);
                        });
    }

    /**
     * For a streak freeze on {@code date}: the running program, if {@code date} is one of
     * its days and that day's quests are not all done; empty otherwise.
     */
    @Transactional(readOnly = true)
    public Optional<ForgeProgram> freezableProgram(UUID userId, LocalDate date) {
        return programs.findFirstByUserIdAndStatus(userId, ForgeProgramStatus.ACTIVE)
                .filter(p -> !date.isBefore(p.getStartDate()) && !date.isAfter(p.getEndDate()))
                .filter(p -> {
                    List<ForgeQuest> day = quests.findAllByProgramIdAndQuestDate(p.getId(), date);
                    return day.isEmpty() || day.stream().anyMatch(q -> !q.isDone());
                });
    }

    /** The Forge 66 streak as it stood going into {@code date} (that day itself still open). */
    @Transactional(readOnly = true)
    public int streakGoingInto(UUID userId, LocalDate date) {
        return progressFor(userId, date, settingsProvider.current()).currentStreak();
    }

    private Progress progressFor(UUID userId, LocalDate today, ForgeSettings settings) {
        Map<String, ForgeQuestTemplate> byCode = templatesByCode();
        List<ForgeProgram> all = programs.findAllByUserIdOrderByStartDateAscCreatedAtAsc(userId);
        List<QuestFact> facts =
                quests.findAllByUserIdOrderByQuestDateAsc(userId).stream()
                        .map(q -> new QuestFact(q.getProgramId(), q.getQuestDate(), areaOf(byCode, q), q.getXp(), q.isDone()))
                        .toList();
        Progress base = ForgeProgressCalculator.compute(all, facts, today, settings, frozenDays.forForge(userId));
        Map<UUID, Map<ForgeArea, Integer>> bossXp = bosses.defeatedXpByProgramAndArea(userId);
        if (bossXp.isEmpty()) {
            return base;
        }
        // A defeated boss adds its XP to the total (lifetime) and to its own program's stats.
        Map<UUID, Map<ForgeArea, Integer>> programStats = new java.util.HashMap<>();
        base.programStats().forEach((id, stats) -> {
            Map<ForgeArea, Integer> merged = new java.util.EnumMap<>(stats);
            bossXp.getOrDefault(id, Map.of()).forEach((area, xp) -> merged.merge(area, xp, Integer::sum));
            programStats.put(id, merged);
        });
        int total = base.totalXp() + bossXp.values().stream()
                .flatMap(m -> m.values().stream()).mapToInt(Integer::intValue).sum();
        UUID shownProgram = all.stream().filter(ForgeProgram::isActive).findFirst()
                .or(() -> all.isEmpty() ? Optional.empty() : Optional.of(all.get(all.size() - 1)))
                .map(ForgeProgram::getId)
                .orElse(null);
        Map<ForgeArea, Integer> stats = shownProgram == null ? base.stats() : programStats.getOrDefault(shownProgram, base.stats());
        return new Progress(
                total,
                LevelCurve.levelFor(total, settings.levelBase(), settings.levelExponent()),
                base.currentStreak(),
                base.bestStreak(),
                stats,
                base.daysCompleted(),
                base.days(),
                programStats);
    }

    private Overview buildOverview(UUID userId, LocalDate today) {
        ForgeSettings settings = settingsProvider.current();
        List<ForgeProgram> all = programs.findAllByUserIdOrderByStartDateAscCreatedAtAsc(userId);
        Optional<ForgeProgram> active = all.stream().filter(ForgeProgram::isActive).findFirst();
        Optional<ForgeProgram> lastFinished =
                all.stream()
                        .filter(p -> !p.isActive())
                        .max(Comparator.comparing(ForgeProgram::getStartDate).thenComparing(ForgeProgram::getCreatedAt));

        List<ForgeQuest> todays =
                active.map(p -> quests.findAllByProgramIdAndQuestDate(p.getId(), today)).orElse(List.of());

        return new Overview(
                today, settings, active, lastFinished, todays, templatesByCode(), progressFor(userId, today, settings),
                active.flatMap(p -> bosses.currentFight(p.getId(), today)));
    }

    private Map<String, ForgeQuestTemplate> templatesByCode() {
        return templates.findAll().stream().collect(Collectors.toMap(ForgeQuestTemplate::getCode, Function.identity()));
    }

    private static ForgeArea areaOf(Map<String, ForgeQuestTemplate> byCode, ForgeQuest quest) {
        if (quest.isCustom()) {
            return quest.getArea();
        }
        ForgeQuestTemplate template = byCode.get(quest.getTemplateCode());
        if (template == null) {
            throw new IllegalStateException("No quest template '" + quest.getTemplateCode() + "'");
        }
        return template.getArea();
    }

    private LocalDate todayFor(UUID userId) {
        return dayService.today(dayService.zoneOf(identity.requireSettings(userId).getTimeZone()));
    }

    private static ApiException alreadyRunning() {
        return new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "You already have a Forge 66 program running.");
    }
}
