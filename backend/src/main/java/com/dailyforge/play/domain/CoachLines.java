package com.dailyforge.play.domain;

/**
 * Coach voices (fun idea F10): the wording of the daily reminder and the missed-day push in
 * each voice. The frontend words its toasts the same way (core/coach).
 */
public final class CoachLines {

    public enum Voice { STANDARD, SERGEANT, ZEN, SARCASTIC }

    private CoachLines() {}

    public static Voice voice(String value) {
        try {
            return value == null ? Voice.STANDARD : Voice.valueOf(value);
        } catch (IllegalArgumentException e) {
            return Voice.STANDARD;
        }
    }

    /** {@code items}: "Plank (day 12), Read, 60 g protein". */
    public static String stillToDo(Voice voice, String items) {
        return switch (voice) {
            case STANDARD -> "Still to do: " + items;
            case SERGEANT -> "On your feet! Still on the list: " + items + ". No excuses.";
            case ZEN -> "When you're ready: " + items + ". One step at a time.";
            case SARCASTIC -> "Bold of you to relax. Still waiting: " + items + ".";
        };
    }

    public static String missedDay(Voice voice) {
        return switch (voice) {
            case STANDARD -> "Yesterday was a gym day with no workout. Today's a fresh start.";
            case SERGEANT -> "You skipped yesterday, recruit. Make it up today. Move!";
            case ZEN -> "Yesterday was a rest you didn't plan. Today, return gently.";
            case SARCASTIC -> "Yesterday's gym day called. It says it felt very ignored.";
        };
    }
}
