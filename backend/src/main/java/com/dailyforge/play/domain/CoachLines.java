package com.dailyforge.play.domain;

/**
 * Coach voices (fun idea F10): the wording of the daily reminder in each voice. The frontend words its toasts the same way (core/coach).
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
}
