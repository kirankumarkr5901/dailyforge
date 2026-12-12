package com.dailyforge.play.domain;

import com.dailyforge.adventure.domain.AdventureSupport;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spare-day roulette (fun idea F4): on a Spare plan day, spin for the session. Five
 * built-in options plus the user's own; the result is kept for the day, with one re-spin.
 */
@Service
public class RouletteService {

    public static final int MAX_SPINS = 2;

    public record Option(String id, String label, String how, boolean own) {}

    static final List<Option> BUILT_IN = List.of(
            new Option("climb", "Treadmill climb", "30 minutes at a steep incline, brisk walk. Counts toward your expedition.", false),
            new Option("mobility", "Mobility flow", "A full mobility flow from the Mobility page, slow and thorough.", false),
            new Option("sport", "Play a sport", "Badminton, football, swimming: anything with a ball, a net or water.", false),
            new Option("walk", "Long walk", "60 minutes outside at an easy pace. Leave the headphones at home.", false),
            new Option("core", "Core circuit", "4 rounds: 45 s plank, 15 dead bugs, 10 hollow rocks, 20 mountain climbers.", false));

    public record Spin(LocalDate date, String label, String how, int spins, int spinsLeft) {}

    public record Status(List<Option> options, Spin today) {}

    private final JdbcTemplate jdbc;
    private final AdventureSupport support;

    public RouletteService(JdbcTemplate jdbc, AdventureSupport support) {
        this.jdbc = jdbc;
        this.support = support;
    }

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        return new Status(options(userId), spin(userId, support.today(userId)));
    }

    @Transactional
    public Status spin(UUID userId) {
        LocalDate today = support.today(userId);
        Spin current = spin(userId, today);
        if (current != null && current.spinsLeft() == 0) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.CONFLICT, "That was your re-spin. Today's session is set.");
        }
        List<Option> pool = new ArrayList<>(options(userId));
        if (current != null && pool.size() > 1) {
            pool.removeIf(o -> o.label().equals(current.label()));
        }
        Option pick = pool.get(new Random().nextInt(pool.size()));
        if (current == null) {
            jdbc.update("INSERT INTO roulette_spin (user_id, on_date, label, how, spins) VALUES (?, ?, ?, ?, 1)",
                    userId, Date.valueOf(today), pick.label(), pick.how());
        } else {
            jdbc.update("UPDATE roulette_spin SET label = ?, how = ?, spins = spins + 1 WHERE user_id = ? AND on_date = ?",
                    pick.label(), pick.how(), userId, Date.valueOf(today));
        }
        return status(userId);
    }

    @Transactional
    public Status addOption(UUID userId, String label) {
        String clean = label == null ? "" : label.trim();
        if (clean.length() < 2 || clean.length() > 80) {
            throw ApiException.outOfRange("label", "Between 2 and 80 characters.");
        }
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM roulette_option WHERE user_id = ?", Integer.class, userId);
        if (n != null && n >= 15) {
            throw ApiException.outOfRange("label", "The wheel holds 15 of your own options.");
        }
        jdbc.update("INSERT INTO roulette_option (id, user_id, label, created_at) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), userId, clean, Timestamp.from(Instant.now()));
        return status(userId);
    }

    @Transactional
    public Status deleteOption(UUID userId, UUID id) {
        if (jdbc.update("DELETE FROM roulette_option WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("That option");
        }
        return status(userId);
    }

    private List<Option> options(UUID userId) {
        List<Option> all = new ArrayList<>(BUILT_IN);
        all.addAll(jdbc.query("SELECT id, label FROM roulette_option WHERE user_id = ? ORDER BY created_at",
                (rs, i) -> new Option(rs.getString(1), rs.getString(2), null, true), userId));
        return all;
    }

    private Spin spin(UUID userId, LocalDate day) {
        List<Spin> rows = jdbc.query("SELECT label, how, spins FROM roulette_spin WHERE user_id = ? AND on_date = ?",
                (rs, i) -> new Spin(day, rs.getString(1), rs.getString(2), rs.getInt(3), Math.max(0, MAX_SPINS - rs.getInt(3))),
                userId, Date.valueOf(day));
        return rows.isEmpty() ? null : rows.get(0);
    }
}
