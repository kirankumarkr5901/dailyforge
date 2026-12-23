package com.dailyforge.play.domain;

import com.dailyforge.adventure.domain.AdventureMetrics;
import com.dailyforge.adventure.domain.AdventureSupport;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.identity.domain.UserSettings;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the frontend needs for coach voices and the easter eggs (fun ideas F10, F11): the
 * voice, lifetime training days (the 100th, 250th
 * and 500th get a secret message) and whether today is the user's birthday.
 */
@Service
public class CoachService {

    public record Today(LocalDate date, String voice, int trainingDays,
                        boolean trainedToday, boolean birthday) {}

    private static final LocalDate BEGINNING = LocalDate.of(2000, 1, 1);

    private final AdventureMetrics metrics;
    private final AdventureSupport support;
    private final IdentityService identity;

    public CoachService(AdventureMetrics metrics, AdventureSupport support, IdentityService identity) {
        this.metrics = metrics;
        this.support = support;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public Today today(UUID userId) {
        UserSettings settings = identity.requireSettings(userId);
        LocalDate today = support.today(userId);
        LocalDate birth = settings.getBirthDate();
        boolean birthday = birth != null && birth.getMonth() == today.getMonth()
                && (birth.getDayOfMonth() == today.getDayOfMonth()
                        || (birth.getMonthValue() == 2 && birth.getDayOfMonth() == 29 && !today.isLeapYear() && today.getDayOfMonth() == 28));
        return new Today(today, CoachLines.voice(settings.getCoachVoice()).name(),
                metrics.workoutDays(userId, BEGINNING, today), metrics.workoutDays(userId, today, today) > 0, birthday);
    }
}
