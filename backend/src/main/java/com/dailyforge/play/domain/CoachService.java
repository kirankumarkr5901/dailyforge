package com.dailyforge.play.domain;

import com.dailyforge.adventure.domain.AdventureMetrics;
import com.dailyforge.adventure.domain.AdventureSupport;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.identity.domain.UserSettings;
import java.sql.Date;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the frontend needs for coach voices and the easter eggs (fun ideas F10, F11): the
 * voice, whether yesterday was a missed gym day, lifetime training days (the 100th, 250th
 * and 500th get a secret message) and whether today is the user's birthday.
 */
@Service
public class CoachService {

    public record Today(LocalDate date, String voice, boolean missedYesterday, int trainingDays,
                        boolean trainedToday, boolean birthday) {}

    private static final LocalDate BEGINNING = LocalDate.of(2000, 1, 1);

    private final JdbcTemplate jdbc;
    private final AdventureMetrics metrics;
    private final AdventureSupport support;
    private final IdentityService identity;

    public CoachService(JdbcTemplate jdbc, AdventureMetrics metrics, AdventureSupport support, IdentityService identity) {
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.support = support;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public Today today(UUID userId) {
        UserSettings settings = identity.requireSettings(userId);
        LocalDate today = support.today(userId);
        Integer missed = jdbc.queryForObject(
                "SELECT COUNT(*) FROM points_entry WHERE user_id = ? AND rule_code = 'GYM_MISSED' AND occurred_on = ? AND reversed = FALSE",
                Integer.class, userId, Date.valueOf(today.minusDays(1)));
        LocalDate birth = settings.getBirthDate();
        boolean birthday = birth != null && birth.getMonth() == today.getMonth()
                && (birth.getDayOfMonth() == today.getDayOfMonth()
                        || (birth.getMonthValue() == 2 && birth.getDayOfMonth() == 29 && !today.isLeapYear() && today.getDayOfMonth() == 28));
        return new Today(today, CoachLines.voice(settings.getCoachVoice()).name(), missed != null && missed > 0,
                metrics.workoutDays(userId, BEGINNING, today), metrics.workoutDays(userId, today, today) > 0, birthday);
    }
}
