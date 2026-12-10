package com.dailyforge.run.domain;

/** Spec §6: LONG is auto-assigned at 10 km and locked; below that the user picks. */
public enum RunType {
    LONG,
    /** An ordinary run under 10 km, neither intervals nor tempo (owner request). */
    EASY,
    INTERVAL,
    TEMPO
}
