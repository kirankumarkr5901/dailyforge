package com.dailyforge.journal.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.habit.domain.HabitBoardEntry;
import com.dailyforge.habit.domain.HabitBoardService;
import com.dailyforge.habit.domain.HabitDayState;
import com.dailyforge.nutrition.domain.ProteinService;
import com.dailyforge.points.domain.PointsResult;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The guided journal (owner decisions 2026-12-13): tonight's page asks up to three
 * questions picked from what happened that day, answered with a tap and an optional line;
 * the answers become the entry's words. Also the month mosaic, the wins jar, the words
 * used most, and the Sunday "week in a page". Nothing here is sent to any AI.
 */
@Service
public class JournalGuideService {

    public static final String[] MOOD_NAMES = {"Ash", "Low", "Okay", "Good", "On fire"};
    private static final String[] MOOD_WORDS = {"drained", "low", "okay", "good", "on fire"};

    /** {@code sentence} turns an answer into words: {a} is the answer in lower case, {A} as written. */
    public record Question(String key, String kind, String subject, String tag, String title, String why,
            List<String> options, String hint, String sentence) {}

    public record Tonight(LocalDate date, int page, int streak, int winsInJar, List<String> day,
            List<Question> questions, Question wildcard, JournalService.Entry entry) {}

    public record AnswerIn(String key, String answer, String note) {}

    public record Sealed(JournalService.Entry entry, PointsResult points, String stickerLabel, int page, int streak,
            int winsInJar) {}

    public record MonthDay(LocalDate date, Integer mood, String sticker, String preview) {}

    public record Win(LocalDate date, String win) {}

    public record Word(String text, int count) {}

    public record WeekDay(LocalDate date, String label, Integer mood) {}

    public record Week(LocalDate weekStart, int pages, List<WeekDay> days, String moodLine, List<String> lines,
            List<Win> wins, String focus, List<String> focusOptions, String lastFocus, String lastFocusResult) {}

    /** The day in facts, the questions are picked from these. */
    record Facts(String planDay, int sets, String topSet, String prExercise, String prSet, double runKm,
            int habitsDone, int habitsTotal, String openHabit, boolean foodLogged, int proteinG, int proteinTarget,
            int points, String focus) {}

    private static final List<String[]> WILDCARDS = List.of(
            new String[] {"If today were a movie, what would the title be?", "Today as a movie: “{A}”.", "The Grind", "Slow Burn", "Plot Twist", "Main Character"},
            new String[] {"What song would play over today?", "Today's soundtrack: {A}.", "Something loud", "Something slow", "A sad one", "A victory song"},
            new String[] {"Today's weather inside your head?", "Inside my head: {a}.", "Sunny", "Cloudy", "Stormy", "Foggy"},
            new String[] {"Which animal were you today?", "Today I was a {a}.", "Lion", "Sloth", "Owl", "Squirrel"},
            new String[] {"If today had a colour, which?", "Today's colour: {a}.", "Orange", "Grey", "Blue", "Green"},
            new String[] {"What would you tell this morning's you?", "To this morning's me: {a}.", "Relax", "Eat more", "Sleep earlier", "You've got this"},
            new String[] {"Today's level in a video game?", "Today's level: {a}.", "Tutorial", "Side quest", "Boss fight", "Bonus round"},
            new String[] {"How much battery is left?", "Battery left tonight: {a}.", "Full", "Half", "Low", "Running on fumes"},
            new String[] {"Which meal was today?", "Today was {a}.", "A feast", "A snack", "Leftovers", "Spicy"},
            new String[] {"Today's speed?", "Today's speed: {a}.", "Sprint", "Jog", "Walk", "Standing still"},
            new String[] {"Who deserves a thank-you today?", "A thank-you goes to {a}.", "Family", "A friend", "A colleague", "Me"},
            new String[] {"What did you need more of today?", "Needed more {a} today.", "Sleep", "Time", "Food", "Quiet"},
            new String[] {"What would make tomorrow 1% better?", "Tomorrow, 1% better: {a}.", "Early night", "Plan the day", "A walk", "Less phone"},
            new String[] {"Today in one word?", "Today in one word: {a}.", "Busy", "Calm", "Messy", "Good"},
            new String[] {"Which emoji face was today?", "Today's face: {a}.", "Grinning", "Meh", "Tired", "Determined"},
            new String[] {"Today's main character energy?", "Today I was {a}.", "The hero", "The sidekick", "The extra", "The villain"},
            new String[] {"What did your body ask for tonight?", "My body wants {a}.", "A stretch", "Food", "Sleep", "A walk"},
            new String[] {"Where did your mind wander most?", "My mind kept going to {a}.", "Work", "The future", "The past", "Nowhere"},
            new String[] {"How brave were you today?", "Bravery today: {a}.", "Very", "A little", "Not today", "Didn't need to be"},
            new String[] {"Pick tonight's reward.", "Tonight's reward: {a}.", "Early bed", "A show", "A treat", "A long shower"},
            new String[] {"Today's best moment was...", "Best moment: {a}.", "Morning", "Afternoon", "Evening", "Right now"},
            new String[] {"If today got a score out of 10?", "Today scores {a} out of 10.", "10", "7", "5", "3"},
            new String[] {"What did you learn today?", "Learned something about {a}.", "Myself", "Work", "Training", "People"},
            new String[] {"Which superpower would have helped today?", "Today's missing superpower: {a}.", "More time", "Endless energy", "Mind reading", "Teleporting"},
            new String[] {"How social were you today?", "Social level today: {a}.", "Very", "Just enough", "Not much", "Hermit mode"});

    private static final Pattern TAG = Pattern.compile("#([\\p{L}\\p{N}_]{2,30})");

    private final JdbcTemplate jdbc;
    private final JournalService journal;
    private final HabitBoardService habits;
    private final ProteinService nutrition;

    public JournalGuideService(JdbcTemplate jdbc, JournalService journal, HabitBoardService habits, ProteinService nutrition) {
        this.jdbc = jdbc;
        this.journal = journal;
        this.habits = habits;
        this.nutrition = nutrition;
    }

    // ---------------------------------------------------------------- tonight's page

    @Transactional(readOnly = true)
    public Tonight tonight(UUID userId, LocalDate date) {
        Facts f = facts(userId, date);
        return new Tonight(date, page(userId, date), streak(userId, date), winsInJar(userId), dayChips(f),
                questions(f, date), wildcard(date), journal.get(userId, date).orElse(null));
    }

    /** The first question tonight, for the evening push; null when the day is already written. */
    @Transactional(readOnly = true)
    public String firstQuestion(UUID userId, LocalDate date) {
        Optional<JournalService.Entry> e = journal.get(userId, date);
        if (e.map(x -> x.guided() || x.earned()).orElse(false)) {
            return null;
        }
        return questions(facts(userId, date), date).get(0).title();
    }

    @Transactional
    public Sealed seal(UUID userId, LocalDate date, int mood, List<AnswerIn> answers) {
        if (mood < 1 || mood > 5) {
            throw ApiException.outOfRange("mood", "Pick a flame from 1 to 5.");
        }
        Facts f = facts(userId, date);
        Map<String, Question> byKey = new LinkedHashMap<>();
        questions(f, date).forEach(q -> byKey.put(q.key(), q));
        Question wild = wildcard(date);
        byKey.put(wild.key(), wild);
        List<JournalService.Answer> kept = new ArrayList<>();
        List<String> lines = new ArrayList<>();
        lines.add("Felt " + MOOD_WORDS[mood - 1] + " tonight.");
        String win = "";
        boolean wildUsed = false;
        for (AnswerIn a : answers == null ? List.<AnswerIn>of() : answers) {
            Question q = byKey.get(a.key());
            String answer = a.answer() == null ? "" : a.answer().strip();
            String note = a.note() == null ? "" : a.note().strip();
            if (q == null || (answer.isEmpty() && note.isEmpty())) {
                continue;
            }
            if ("WILD".equals(q.kind())) {
                if (wildUsed) continue; // one roll a night
                wildUsed = true;
            }
            if (answer.isEmpty()) answer = note;
            if ("WIN".equals(q.kind())) {
                win = "Something else".equals(answer) && !note.isEmpty() ? note : answer;
                lines.add("Win: " + win + (note.isEmpty() || win.equals(note) ? "." : " (" + note + ")."));
            } else {
                lines.add(sentence(q, answer, note));
            }
            kept.add(new JournalService.Answer(q.kind(), q.subject(), q.title(), answer, note));
        }
        if (kept.isEmpty()) {
            throw ApiException.outOfRange("answers", "Answer at least one question to seal tonight's page.");
        }
        String sticker = sticker(f, mood, kept);
        JournalService.Write w = journal.finishGuided(userId, date, mood, String.join(" ", lines), win, sticker, kept);
        if (f.focus() != null) {
            kept.stream().filter(a -> "FOCUS".equals(a.kind())).findFirst().ifPresent(a -> jdbc.update(
                    "UPDATE journal_week_focus SET result = ?, updated_at = ? WHERE user_id = ? AND week_start = ?",
                    a.answer(), Timestamp.from(Instant.now()), userId, date.minusDays(6)));
        }
        return new Sealed(w.entry(), w.points(), stickerLabel(sticker), page(userId, date), streak(userId, date),
                winsInJar(userId));
    }

    static String sentence(Question q, String answer, String note) {
        String lower = answer.isEmpty() ? answer : Character.toLowerCase(answer.charAt(0)) + answer.substring(1);
        String s = q.sentence() == null ? q.title() + " " + answer + "." : q.sentence().replace("{a}", lower).replace("{A}", answer);
        if (!note.isEmpty() && !note.equals(answer)) {
            String n = note.endsWith(".") || note.endsWith("!") || note.endsWith("?") ? note : note + ".";
            s = s + " " + Character.toUpperCase(n.charAt(0)) + n.substring(1);
        }
        return s;
    }

    static String sticker(Facts f, int mood, List<JournalService.Answer> answers) {
        if (f.prExercise() != null) return "NEW_BEST";
        boolean tough = answers.stream().anyMatch(a -> ("TRAINING".equals(a.kind()) || "RUN".equals(a.kind()))
                && List.of("Heavy", "Rough", "Hard", "Brutal").contains(a.answer()));
        if (tough || (mood <= 2 && (f.sets() > 0 || f.runKm() > 0))) return "SHOWED_UP";
        if (mood == 5) return "BLAZING";
        if (f.habitsTotal() > 0 && f.habitsDone() == f.habitsTotal()) return "CLEAN_SWEEP";
        return "HONEST";
    }

    public static String stickerLabel(String sticker) {
        if (sticker == null) return null;
        return switch (sticker) {
            case "NEW_BEST" -> "New best";
            case "SHOWED_UP" -> "Showed up anyway";
            case "BLAZING" -> "Blazing night";
            case "CLEAN_SWEEP" -> "Clean sweep";
            default -> "Honest page";
        };
    }

    // ---------------------------------------------------------------- facts and questions

    Facts facts(UUID userId, LocalDate date) {
        // Workouts: sets, the plan day, the top set, and a new best if one beat everything before today.
        List<Map<String, Object>> sets = jdbc.queryForList(
                "SELECT ws.exercise_id, e.name, e.measure, ws.total_weight_kg, ws.reps, sess.day_index, p.day_labels "
                        + "FROM workout_set ws JOIN workout_session sess ON sess.id = ws.session_id "
                        + "JOIN exercise e ON e.id = ws.exercise_id LEFT JOIN workout_plan p ON p.id = sess.plan_id "
                        + "WHERE sess.user_id = ? AND sess.occurred_on = ? AND ws.deleted_at IS NULL", userId, date);
        String planDay = null;
        String topSet = null;
        double topE1rm = 0;
        Map<Object, double[]> bestToday = new HashMap<>(); // exercise → {e1rm, kg, reps}
        Map<Object, String> names = new HashMap<>();
        for (Map<String, Object> r : sets) {
            if (planDay == null && r.get("day_index") instanceof Number n && n.intValue() > 0) {
                planDay = label((String) r.get("day_labels"), n.intValue());
            }
            if (!"REPS".equals(r.get("measure"))) continue;
            double kg = ((Number) r.get("total_weight_kg")).doubleValue();
            int reps = ((Number) r.get("reps")).intValue();
            if (kg <= 0 || reps <= 0) continue;
            double e = e1rm(kg, reps);
            names.put(r.get("exercise_id"), (String) r.get("name"));
            bestToday.merge(r.get("exercise_id"), new double[] {e, kg, reps}, (a, b) -> a[0] >= b[0] ? a : b);
            if (e > topE1rm) {
                topE1rm = e;
                topSet = r.get("name") + " " + kg(kg) + " kg";
            }
        }
        String prExercise = null;
        String prSet = null;
        double prGain = 0;
        for (Map.Entry<Object, double[]> b : bestToday.entrySet()) {
            Double before = null;
            for (Map<String, Object> r : jdbc.queryForList(
                    "SELECT ws.total_weight_kg, ws.reps FROM workout_set ws JOIN workout_session sess ON sess.id = ws.session_id "
                            + "WHERE sess.user_id = ? AND sess.occurred_on < ? AND ws.exercise_id = ? AND ws.deleted_at IS NULL",
                    userId, date, b.getKey())) {
                double e = e1rm(((Number) r.get("total_weight_kg")).doubleValue(), ((Number) r.get("reps")).intValue());
                before = before == null ? e : Math.max(before, e);
            }
            if (before != null && b.getValue()[0] > before + 0.01 && b.getValue()[0] - before > prGain) {
                prGain = b.getValue()[0] - before;
                prExercise = names.get(b.getKey());
                prSet = kg(b.getValue()[1]) + " kg × " + (int) b.getValue()[2];
            }
        }
        Integer runM = jdbc.queryForObject(
                "SELECT COALESCE(SUM(distance_meters), 0) FROM run WHERE user_id = ? AND occurred_on = ? AND deleted_at IS NULL",
                Integer.class, userId, date);
        int done = 0;
        int total = 0;
        String open = null;
        for (HabitBoardEntry h : habits.board(userId, date).habits()) {
            if (h.state() == HabitDayState.PLANNED || h.state() == HabitDayState.FLEX) continue;
            total++;
            if (h.state() == HabitDayState.DONE) done++;
            else if (open == null) open = h.name();
        }
        var food = nutrition.day(userId, date);
        Integer points = jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE user_id = ? AND occurred_on = ?",
                Integer.class, userId, date);
        String focus = null;
        if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            List<String> f = jdbc.queryForList(
                    "SELECT focus FROM journal_week_focus WHERE user_id = ? AND week_start = ? AND result IS NULL",
                    String.class, userId, date.minusDays(6));
            focus = f.isEmpty() ? null : f.get(0);
        }
        return new Facts(planDay, sets.size(), topSet, prExercise, prSet, runM == null ? 0 : runM / 1000.0, done, total,
                open, !food.logs().isEmpty(), (int) Math.round(food.totalG()), food.targetG(),
                points == null ? 0 : points, focus);
    }

    static List<String> dayChips(Facts f) {
        List<String> chips = new ArrayList<>();
        if (f.sets() > 0) {
            String head = f.planDay() != null ? f.planDay() + " day" : f.sets() + " sets";
            chips.add(f.topSet() != null ? head + " · " + f.topSet() : head);
        }
        if (f.runKm() > 0) chips.add(km(f.runKm()) + " km run");
        if (f.habitsTotal() > 0) chips.add(f.habitsDone() + " of " + f.habitsTotal() + " habits");
        if (f.foodLogged() && f.proteinTarget() > 0) chips.add("Protein " + f.proteinG() + " of " + f.proteinTarget() + " g");
        if (f.points() != 0) chips.add((f.points() > 0 ? "+" : "") + f.points() + " pts");
        return chips;
    }

    /** Two questions from the day, most telling first, then the win. Never fewer than two. */
    static List<Question> questions(Facts f, LocalDate date) {
        List<Question> picks = new ArrayList<>();
        if (f.focus() != null) {
            picks.add(new Question("focus", "FOCUS", f.focus(), "This week's focus",
                    "This week's focus was \"" + f.focus() + "\". How did it go?", "You picked it last Sunday.",
                    List.of("Nailed it", "Mostly", "Half the time", "Not really"), "What helped or got in the way?",
                    "This week's focus (" + f.focus() + "): {a}."));
        }
        if (f.prExercise() != null) {
            picks.add(new Question("train", "TRAINING", f.prExercise(), "From your workout",
                    "New best on " + f.prExercise() + ": " + f.prSet() + ". How did it feel?",
                    "Your strongest " + f.prExercise() + " yet. Worth remembering how it felt.",
                    List.of("Strong", "Solid", "Heavy", "Rough"), "e.g. the last rep moved fast",
                    "New best on " + f.prExercise() + " (" + f.prSet() + "), and it felt {a}."));
        } else if (f.sets() > 0) {
            String day = f.planDay() != null ? f.planDay() + " day" : "Training";
            picks.add(new Question("train", "TRAINING", day, "From your workout",
                    day + " done, " + f.sets() + " sets. How did it feel?",
                    f.topSet() != null ? "Top set: " + f.topSet() + "." : "Every session counts.",
                    List.of("Strong", "Solid", "Heavy", "Rough"), "e.g. shoulder felt tight",
                    day + " felt {a}."));
        }
        if (f.runKm() > 0) {
            picks.add(new Question("run", "RUN", km(f.runKm()) + " km run", "From your run",
                    "You ran " + km(f.runKm()) + " km. How did it feel?", "Effort, legs, breathing, anything.",
                    List.of("Easy", "Steady", "Hard", "Brutal"), "e.g. legs felt heavy at the start",
                    "The " + km(f.runKm()) + " km run felt {a}."));
        }
        if (f.openHabit() != null) {
            picks.add(new Question("habit", "HABIT", f.openHabit(), "From your habits",
                    f.openHabit() + " isn't ticked yet. What got in the way?", "No judgement, just noticing.",
                    List.of("Tired", "No time", "Forgot", "Phone won", "Still on it"), "e.g. scrolled till late",
                    f.openHabit() + " wasn't ticked: {a}."));
        }
        if (f.foodLogged() && f.proteinTarget() > 0) {
            boolean hit = f.proteinG() >= f.proteinTarget();
            picks.add(hit
                    ? new Question("food", "FOOD", "Protein", "From your food",
                            "Protein hit: " + f.proteinG() + " of " + f.proteinTarget() + " g. How was eating today?",
                            "Food is half the training.", List.of("On point", "Okay", "Off track"), "e.g. cooked at home",
                            "Eating today: {a}.")
                    : new Question("food", "FOOD", "Protein", "From your food",
                            "Protein is at " + f.proteinG() + " of " + f.proteinTarget() + " g. What happened with food?",
                            "Spotting why helps next time.", List.of("Busy day", "Not hungry", "Ate out", "Still eating"),
                            "e.g. skipped lunch", "Protein came up short: {a}."));
        }
        if (f.sets() == 0 && f.runKm() == 0) {
            picks.add(new Question("rest", "REST", "Rest day", "Rest day",
                    "No training today. How does your body feel?", "Rest is part of the plan.",
                    List.of("Fresh", "A bit sore", "Very sore", "Restless"), "e.g. legs still sore from Friday",
                    "Rest day, body felt {a}."));
        }
        picks.add(new Question("energy", "GENERAL", null, "Your day", "What took most of your energy today?",
                "First thing that comes to mind.", List.of("Work", "Training", "People", "Screens", "Rest"),
                "e.g. a long meeting", "Most of my energy went to {a}."));
        picks.add(new Question("mind", "GENERAL", null, "Your day", "What's on your mind tonight?",
                "Writing it down makes it smaller.", List.of("Work", "Health", "Family", "Money", "Nothing much"),
                "Say it in a few words", "On my mind tonight: {a}."));
        List<Question> out = new ArrayList<>(picks.subList(0, 2));
        out.add(winQuestion(f));
        return out;
    }

    static Question winQuestion(Facts f) {
        List<String> options = new ArrayList<>();
        if (f.prExercise() != null) options.add("New best on " + f.prExercise());
        else if (f.sets() > 0) options.add((f.planDay() != null ? f.planDay() + " day" : "Workout") + " done");
        if (f.runKm() > 0) options.add(km(f.runKm()) + " km run");
        if (f.habitsTotal() > 0 && f.habitsDone() == f.habitsTotal()) options.add("All habits done");
        else if (f.habitsDone() > 0) options.add(f.habitsDone() + " of " + f.habitsTotal() + " habits");
        if (f.foodLogged() && f.proteinTarget() > 0 && f.proteinG() >= f.proteinTarget()) options.add("Hit my protein");
        if (options.size() < 2) options.add("Got through the day");
        if (options.size() < 3) options.add("Rested well");
        options.add("Something else");
        return new Question("win", "WIN", null, "Your win", "Pick tonight's win.", "It goes in your wins jar.",
                options, "Say it in your words", "Win: {A}.");
    }

    /** One wildcard a night, the same all night. */
    static Question wildcard(LocalDate date) {
        String[] w = WILDCARDS.get((int) Math.floorMod(date.toEpochDay(), WILDCARDS.size()));
        return new Question("wild", "WILD", null, "Wildcard", w[0], "Rolled by the dice. Any answer is a good one.",
                List.of(w[2], w[3], w[4], w[5]), "Make up your own", w[1]);
    }

    // ---------------------------------------------------------------- the book

    @Transactional(readOnly = true)
    public List<MonthDay> month(UUID userId, YearMonth month) {
        return jdbc.queryForList(
                "SELECT entry_date, mood, sticker, note, win FROM journal_entry WHERE user_id = ? "
                        + "AND entry_date BETWEEN ? AND ? ORDER BY entry_date",
                userId, month.atDay(1), month.atEndOfMonth()).stream()
                .map(r -> new MonthDay(toDate(r.get("entry_date")),
                        r.get("mood") instanceof Number n ? n.intValue() : null,
                        (String) r.get("sticker"), preview((String) r.get("note"), (String) r.get("win"))))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Win> wins(UUID userId) {
        return jdbc.queryForList(
                "SELECT entry_date, win FROM journal_entry WHERE user_id = ? AND win <> '' ORDER BY entry_date DESC LIMIT 500",
                userId).stream().map(r -> new Win(toDate(r.get("entry_date")), (String) r.get("win"))).toList();
    }

    /** Your own #tags, plus the answers you give most often (tired, no time...). */
    @Transactional(readOnly = true)
    public List<Word> words(UUID userId) {
        Map<String, Integer> counts = new HashMap<>();
        for (String note : jdbc.queryForList(
                "SELECT note FROM journal_entry WHERE user_id = ? AND note LIKE '%#%'", String.class, userId)) {
            Matcher m = TAG.matcher(note);
            while (m.find()) counts.merge("#" + m.group(1).toLowerCase(Locale.ROOT), 1, Integer::sum);
        }
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT LOWER(answer) AS answer, COUNT(*) AS n FROM journal_answer WHERE user_id = ? "
                        + "AND kind IN ('TRAINING', 'RUN', 'HABIT', 'FOOD', 'REST', 'GENERAL') GROUP BY LOWER(answer)", userId)) {
            counts.merge((String) r.get("answer"), ((Number) r.get("n")).intValue(), Integer::sum);
        }
        return counts.entrySet().stream()
                .filter(e -> e.getValue() >= 2)
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(10).map(e -> new Word(e.getKey(), e.getValue())).toList();
    }

    // ---------------------------------------------------------------- the week

    @Transactional(readOnly = true)
    public Week week(UUID userId, LocalDate anyDay) {
        LocalDate start = anyDay.with(DayOfWeek.MONDAY);
        LocalDate end = start.plusDays(6);
        Map<LocalDate, Map<String, Object>> entries = new LinkedHashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT entry_date, mood, note, win FROM journal_entry WHERE user_id = ? AND entry_date BETWEEN ? AND ?",
                userId, start, end)) {
            entries.put(toDate(r.get("entry_date")), r);
        }
        List<LocalDate> trained = jdbc.queryForList(
                "SELECT DISTINCT occurred_on FROM workout_session sess WHERE user_id = ? AND occurred_on BETWEEN ? AND ? "
                        + "AND EXISTS (SELECT 1 FROM workout_set ws WHERE ws.session_id = sess.id AND ws.deleted_at IS NULL) "
                        + "UNION SELECT DISTINCT occurred_on FROM run WHERE user_id = ? AND occurred_on BETWEEN ? AND ? AND deleted_at IS NULL",
                Object.class, userId, start, end, userId, start, end).stream().map(JournalGuideService::toDate).toList();
        List<WeekDay> days = new ArrayList<>();
        List<Integer> trainMoods = new ArrayList<>();
        List<Integer> restMoods = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate d = start.plusDays(i);
            Integer mood = entries.containsKey(d) && entries.get(d).get("mood") instanceof Number n ? n.intValue() : null;
            days.add(new WeekDay(d, d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH), mood));
            if (mood != null) (trained.contains(d) ? trainMoods : restMoods).add(mood);
        }
        String moodLine = null;
        if (trainMoods.size() >= 2 && restMoods.size() >= 2) {
            double diff = avg(trainMoods) - avg(restMoods);
            if (Math.abs(diff) >= 0.5) {
                moodLine = "Your mood was " + String.format(Locale.ENGLISH, "%.1f", Math.abs(diff)) + " flames "
                        + (diff > 0 ? "higher" : "lower") + " on training days than rest days.";
            }
        }
        List<String> lines = new ArrayList<>();
        List<WeekDay> rated = days.stream().filter(d -> d.mood() != null).toList();
        if (!rated.isEmpty()) {
            WeekDay best = rated.stream().max(Comparator.comparingInt(WeekDay::mood).thenComparing(WeekDay::date)).orElseThrow();
            WeekDay worst = rated.stream().min(Comparator.comparingInt(WeekDay::mood).thenComparing(WeekDay::date)).orElseThrow();
            lines.add("Best night: " + longDay(best.date()) + ". " + highlight(entries.get(best.date())));
            if (worst.mood() < best.mood()) {
                lines.add("Hardest: " + longDay(worst.date()) + ". " + highlight(entries.get(worst.date())));
            }
        }
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT subject, answer, COUNT(*) AS n FROM journal_answer WHERE user_id = ? AND kind = 'HABIT' "
                        + "AND entry_date BETWEEN ? AND ? GROUP BY subject, answer ORDER BY n DESC", userId, start, end)) {
            String subject = (String) r.get("subject");
            Integer times = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM journal_answer WHERE user_id = ? AND kind = 'HABIT' AND subject = ? AND entry_date BETWEEN ? AND ?",
                    Integer.class, userId, subject, start, end);
            if (times != null && times >= 2) {
                int n = ((Number) r.get("n")).intValue();
                lines.add("Pattern: " + subject + " went unticked " + times + " times"
                        + (n >= 2 ? ", " + (n == times ? "every time" : n + " of them") + " because of \"" + ((String) r.get("answer")).toLowerCase(Locale.ROOT) + "\"." : "."));
                break;
            }
        }
        List<Win> wins = entries.entrySet().stream()
                .filter(e -> e.getValue().get("win") instanceof String w && !w.isBlank())
                .map(e -> new Win(e.getKey(), (String) e.getValue().get("win"))).toList();
        List<String> options = new ArrayList<>();
        for (String l : lines) {
            if (l.startsWith("Pattern: ")) options.add(l.substring(9, l.indexOf(" went unticked")) + " every day");
        }
        options.add("Sleep earlier");
        options.add("Less phone at night");
        options.add("Train " + Math.min(6, trained.size() + 1) + " days");
        options.add("Drink more water");
        String focus = focusFor(userId, end.plusDays(1));
        Map<String, Object> last = jdbc.queryForList(
                "SELECT focus, result FROM journal_week_focus WHERE user_id = ? AND week_start = ?", userId, start)
                .stream().findFirst().orElse(Map.of());
        return new Week(start, entries.size(), days, moodLine, lines, wins, focus, options,
                (String) last.get("focus"), (String) last.get("result"));
    }

    /** Picks next week's one focus on the Sunday page (week_start = the coming Monday). */
    @Transactional
    public void setFocus(UUID userId, LocalDate weekStart, String focus) {
        if (weekStart.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw ApiException.outOfRange("weekStart", "A week starts on a Monday.");
        }
        String f = focus == null ? "" : focus.strip();
        if (f.length() > 120) f = f.substring(0, 120);
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("DELETE FROM journal_week_focus WHERE user_id = ? AND week_start = ?", userId, weekStart);
        if (!f.isEmpty()) {
            jdbc.update("INSERT INTO journal_week_focus (user_id, week_start, focus, updated_at) VALUES (?, ?, ?, ?)",
                    userId, weekStart, f, now);
        }
    }

    private String focusFor(UUID userId, LocalDate weekStart) {
        List<String> f = jdbc.queryForList(
                "SELECT focus FROM journal_week_focus WHERE user_id = ? AND week_start = ?", String.class, userId, weekStart);
        return f.isEmpty() ? null : f.get(0);
    }

    // ---------------------------------------------------------------- counts

    int page(UUID userId, LocalDate date) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM journal_entry WHERE user_id = ? AND entry_date <= ? "
                        + "AND (guided_done = TRUE OR first_written_on IS NOT NULL)", Integer.class, userId, date);
        return n == null ? 0 : n;
    }

    /** Nights in a row with a written page, ending tonight (or last night, while tonight is still open). */
    int streak(UUID userId, LocalDate date) {
        List<LocalDate> dates = jdbc.queryForList(
                "SELECT entry_date FROM journal_entry WHERE user_id = ? AND entry_date <= ? "
                        + "AND (guided_done = TRUE OR first_written_on IS NOT NULL) ORDER BY entry_date DESC LIMIT 400",
                Object.class, userId, date).stream().map(JournalGuideService::toDate).toList();
        LocalDate expect = !dates.isEmpty() && dates.get(0).equals(date) ? date : date.minusDays(1);
        int n = 0;
        for (LocalDate d : dates) {
            if (d.equals(date) && !expect.equals(date)) continue;
            if (!d.equals(expect)) break;
            n++;
            expect = expect.minusDays(1);
        }
        return n;
    }

    int winsInJar(UUID userId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM journal_entry WHERE user_id = ? AND win <> ''", Integer.class, userId);
        return n == null ? 0 : n;
    }

    // ---------------------------------------------------------------- helpers

    private static String highlight(Map<String, Object> entry) {
        if (entry == null) return "";
        String win = (String) entry.get("win");
        if (win != null && !win.isBlank()) return "Win: " + win + ".";
        String note = (String) entry.get("note");
        if (note == null || note.isBlank()) return "";
        String[] sentences = note.split("(?<=[.!?])\\s+");
        String pick = sentences.length > 1 && sentences[0].startsWith("Felt ") ? sentences[1] : sentences[0];
        return pick.length() > 100 ? pick.substring(0, 97) + "..." : pick;
    }

    private static String preview(String note, String win) {
        String n = note == null ? "" : note.strip();
        if (n.startsWith("Felt ")) {
            int dot = n.indexOf(". ");
            if (dot > 0) n = n.substring(dot + 2);
        }
        if (n.isEmpty()) n = win == null || win.isBlank() ? "" : "Win: " + win;
        return n.length() > 120 ? n.substring(0, 117) + "..." : n;
    }

    private static String longDay(LocalDate d) {
        return d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }

    private static double avg(List<Integer> xs) {
        return xs.stream().mapToInt(Integer::intValue).average().orElse(0);
    }

    static double e1rm(double kg, int reps) {
        return reps <= 1 ? kg : kg * (1 + reps / 30.0);
    }

    static String label(String labels, int dayIndex) {
        String[] parts = labels == null ? new String[0] : labels.split("\\|", -1);
        return dayIndex <= parts.length && !parts[dayIndex - 1].isBlank() ? parts[dayIndex - 1] : "Day " + dayIndex;
    }

    static String kg(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ENGLISH, "%.1f", v);
    }

    static String km(double v) {
        return String.format(Locale.ENGLISH, "%.1f", v);
    }

    private static LocalDate toDate(Object value) {
        if (value instanceof java.sql.Date d) return d.toLocalDate();
        return (LocalDate) value;
    }
}
