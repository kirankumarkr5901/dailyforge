package com.dailyforge.adventure.domain;

import java.util.List;

/** What the Gauntlet can hold (owner design 2026-12-23): hard on purpose, but doable in a day. */
public final class GauntletCatalog {

    public enum Kind { REPS, ROUNDS, SKILL, LIFE, OWN, HABIT }

    /** What a score counts; NONE is done or not done. */
    public enum Score { ROUNDS, REPS, SECONDS, NONE }

    /**
     * @param minutes the clock; 0 for no clock
     * @param tap how much one tap of the big button adds
     * @param nextDay done the day after it is dealt ("tomorrow, get up at 5")
     */
    public record Challenge(String key, Kind kind, String title, String how, int minutes, Score score, int tap, boolean nextDay) {}

    static final String HABIT_KEY = "HABIT";
    static final String OWN_PREFIX = "OWN:";

    static final List<Challenge> BUILT_IN = List.of(
            reps("PUSHUPS_15", "Push-ups: 15 minutes", "As many as you can in 15 minutes. Break them up however you like; knees are fine.", 15, 5),
            reps("PULLUPS_15", "Pull-ups: 15 minutes", "As many as you can in 15 minutes. Use a band or slow negatives if you need to.", 15, 1),
            reps("BURPEES_10", "Burpees: 10 minutes", "As many as you can in 10 minutes. Find a pace you can hold.", 10, 5),
            reps("SQUATS_10", "Squats: 10 minutes", "Bodyweight, hips below knees, as many as you can in 10 minutes.", 10, 10),
            reps("DIPS_10", "Dips: 10 minutes", "Bars or a sturdy bench, as many as you can in 10 minutes.", 10, 5),
            reps("SITUPS_10", "Sit-ups: 10 minutes", "All the way up and down, as many as you can in 10 minutes.", 10, 5),

            rounds("TOM_HOLLAND", "The Tom Holland", "15 squats, 10 push-ups, 5 pull-ups. As many rounds as you can in 20 minutes.", 20),
            rounds("BURPEE_LUNGE", "Burpees and lunges", "10 burpees, 20 lunges. As many rounds as you can in 12 minutes.", 12),
            rounds("PULL_DIP", "Pull and dip", "5 pull-ups, 10 dips. As many rounds as you can in 15 minutes.", 15),
            rounds("CORE_ROUNDS", "Core crusher", "20 mountain climbers, 15 sit-ups, 30-second plank. As many rounds as you can in 12 minutes.", 12),
            rounds("JUMP_PRESS", "Jump and press", "10 squat jumps, 10 pike push-ups, 20 high knees. As many rounds as you can in 12 minutes.", 12),
            rounds("BEAR_ROUNDS", "Bear and broad jump", "10 m bear crawl, 5 broad jumps, 10 push-ups. As many rounds as you can in 15 minutes.", 15),

            skill("HANDSTAND", "Handstand practice", "15 minutes of kick-ups or wall holds. Score: your longest hold.", Score.SECONDS),
            skill("CROW", "Crow pose practice", "15 minutes of getting both feet off the floor. Score: your longest hold.", Score.SECONDS),
            skill("L_SIT", "L-sit practice", "15 minutes on the floor or two chairs; tucked knees count. Score: your longest hold.", Score.SECONDS),
            skill("PISTOL", "Pistol squat practice", "15 minutes, using a chair or door frame for balance. Score: your best single leg, in reps.", Score.REPS),
            skill("HOLLOW", "Hollow hold practice", "15 minutes, lower back pressed to the floor. Score: your longest hold.", Score.SECONDS),

            life("COLD_SHOWER", "Two cold minutes", "End your shower with 2 minutes of cold water. Skip it if you have a heart condition.", false),
            life("NO_PHONE", "Three hours without your phone", "Put it in another room for 3 hours while you're awake.", false),
            life("STRANGER", "Talk to a stranger", "Have a real conversation, at least 2 minutes, with someone you don't know.", false),
            life("FIVE_AM", "Up at 5 tomorrow", "Set the alarm for 5 am and get up on the first ring. Go to bed early tonight.", true),
            life("STAIRS", "No lifts today", "Stairs only, all day, wherever you go.", false),
            life("CALL", "The call you've been putting off", "Make it today: the bank, the doctor, a friend you owe one.", false),
            life("SILENCE", "20 minutes of nothing", "Sit for 20 minutes. No phone, no music, no book.", false),
            life("CLEAR_OUT", "The drawer", "Take the messiest drawer or shelf you own and finish it today.", false),
            life("COMPLIMENTS", "Three honest compliments", "Give three people a compliment you mean, out loud.", false));

    private GauntletCatalog() {}

    private static Challenge reps(String key, String title, String how, int minutes, int tap) {
        return new Challenge(key, Kind.REPS, title, how, minutes, Score.REPS, tap, false);
    }

    private static Challenge rounds(String key, String title, String how, int minutes) {
        return new Challenge(key, Kind.ROUNDS, title, how, minutes, Score.ROUNDS, 1, false);
    }

    private static Challenge skill(String key, String title, String how, Score score) {
        return new Challenge(key, Kind.SKILL, title, how, 15, score, 1, false);
    }

    private static Challenge life(String key, String title, String how, boolean nextDay) {
        return new Challenge(key, Kind.LIFE, title, how, 0, Score.NONE, 1, nextDay);
    }

    /** The challenge a dealt card holds. {@code title} and {@code how} are the card's own words, for the user's and for habits. */
    static Challenge of(String key, String title, String how) {
        if (HABIT_KEY.equals(key)) {
            return new Challenge(key, Kind.HABIT, title, how, 0, Score.NONE, 1, false);
        }
        if (key.startsWith(OWN_PREFIX)) {
            return new Challenge(key, Kind.OWN, title, "One of your own.", 0, Score.NONE, 1, false);
        }
        return BUILT_IN.stream().filter(c -> c.key().equals(key)).findFirst().orElse(BUILT_IN.get(0));
    }
}
