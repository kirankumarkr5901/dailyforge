package com.dailyforge.identity.api;

import com.dailyforge.common.error.StaleWrite;
import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.security.CurrentUser;
import com.dailyforge.common.time.DayService;
import com.dailyforge.identity.api.AuthDtos.MeResponse;
import com.dailyforge.identity.api.AuthDtos.SettingsResponse;
import com.dailyforge.identity.api.AuthDtos.UpdateSettingsRequest;
import com.dailyforge.identity.domain.IdentityService;
import com.dailyforge.identity.domain.UserSettings;
import com.dailyforge.identity.repo.UserSettingsRepository;
import jakarta.validation.Valid;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
public class MeController {

    private static final Set<String> UNIT_SYSTEMS = Set.of("METRIC", "IMPERIAL");
    private static final Set<String> COACH_VOICES = Set.of("STANDARD", "SERGEANT", "ZEN", "SARCASTIC");
    private static final Set<String> THEMES = Set.of("SYSTEM", "LIGHT", "DARK");

    private final IdentityService identity;
    private final UserSettingsRepository settingsRepository;
    private final CurrentUser currentUser;
    private final DayService dayService;

    private final com.dailyforge.nutrition.domain.TargetHistoryService targetHistory;

    public MeController(
            IdentityService identity,
            UserSettingsRepository settingsRepository,
            CurrentUser currentUser,
            DayService dayService,
            com.dailyforge.nutrition.domain.TargetHistoryService targetHistory) {
        this.targetHistory = targetHistory;
        this.identity = identity;
        this.settingsRepository = settingsRepository;
        this.currentUser = currentUser;
        this.dayService = dayService;
    }

    /**
     * Reads are open across the API for anonymous browsing, but "me" is the one read
     * that cannot be anonymous — there is no such thing as an anonymous profile.
     */
    @GetMapping
    public MeResponse me() {
        UUID userId = currentUser.require();
        return MeResponse.of(identity.requireUser(userId), identity.requireSettings(userId));
    }

    /**
     * The user's current local date (spec §4.2 — only the server may decide this). A
     * screen that needs "today" before it has any other server response to read it
     * from (the run tracker's log sheet, for one) calls this instead of computing one
     * client-side, which non-negotiable #5 forbids.
     */
    @GetMapping("/today")
    public java.util.Map<String, java.time.LocalDate> today() {
        UUID userId = currentUser.require();
        var zone = dayService.zoneOf(identity.requireSettings(userId).getTimeZone());
        return java.util.Map.of("date", dayService.today(zone));
    }

    @PatchMapping("/settings")
    @Transactional
    public SettingsResponse updateSettings(
            @RequestHeader(value = "If-Match", required = false) Long ifMatch,
            @Valid @RequestBody UpdateSettingsRequest request) {
        UUID userId = currentUser.require();
        UserSettings settings = identity.requireSettings(userId);
        // Settings are the likeliest thing to be edited from two devices — a phone
        // changing the time zone while a desktop sits on a days-old settings form.
        StaleWrite.check(ifMatch, settings.getVersion(), "Your settings");

        if (request.timeZone() != null) {
            // Every streak and heatmap cell in the app resolves through this value, so a
            // bad zone is not a cosmetic error.
            if (!ZoneId.getAvailableZoneIds().contains(request.timeZone())) {
                throw ApiException.outOfRange("timeZone", "That is not a known time zone.");
            }
            settings.setTimeZone(request.timeZone());
        }

        if (request.unitSystem() != null) {
            requireOneOf(request.unitSystem(), UNIT_SYSTEMS, "unitSystem", "That unit system is not supported.");
            settings.setUnitSystem(request.unitSystem());
        }

        if (request.theme() != null) {
            requireOneOf(request.theme(), THEMES, "theme", "That theme is not supported.");
            settings.setTheme(request.theme());
        }

        if (request.commitmentBonus() != null) {
            if (request.commitmentBonus() < 0 || request.commitmentBonus() > 1000) {
                throw ApiException.outOfRange("commitmentBonus", "That looks out of range. Use 0 to 1000.");
            }
            settings.setCommitmentBonus(request.commitmentBonus());
        }

        if (request.heightCm() != null) {
            double height = request.heightCm().doubleValue();
            if (height < 50 || height > 260) {
                throw ApiException.outOfRange("heightCm", "That looks out of range. Check the height.");
            }
            settings.setHeightCm(request.heightCm());
        }
        if (request.stepsTarget() != null) {
            if (request.stepsTarget() < 1000 || request.stepsTarget() > 50_000) {
                throw ApiException.outOfRange("stepsTarget", "Pick a steps target between 1,000 and 50,000.");
            }
            targetHistory.record(
                    settings.getUserId(),
                    com.dailyforge.nutrition.domain.NutritionHistoryService.Metric.STEPS,
                    settings.getStepsTarget(),
                    request.stepsTarget());
            settings.setStepsTarget(request.stepsTarget());
        }

        if (Boolean.TRUE.equals(request.clearBirthDate())) {
            settings.setBirthDate(null);
        } else if (request.birthDate() != null) {
            java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
            if (request.birthDate().isAfter(today.minusYears(10)) || request.birthDate().isBefore(today.minusYears(110))) {
                throw ApiException.outOfRange("birthDate", "That birth date doesn't look right.");
            }
            settings.setBirthDate(request.birthDate());
        }

        if (request.coachVoice() != null) {
            requireOneOf(request.coachVoice(), COACH_VOICES, "coachVoice", "That coach voice doesn't exist.");
            settings.setCoachVoice(request.coachVoice());
        }

        if (request.reminderTime() != null) {
            settings.setReminderTime(request.reminderTime());
        }

        if (Boolean.TRUE.equals(request.onboardingCompleted())
                && settings.getOnboardingCompletedAt() == null) {
            settings.setOnboardingCompletedAt(Instant.now());
        }

        if (request.editingEnabled() != null) {
            settings.setEditingEnabled(request.editingEnabled());
        }

        // Switching features on or off is structure, like adding a habit: it needs
        // "Enable edit" (owner decision). Checked after the editing switch above, so one
        // request may turn editing on and change features together.
        if (request.disabledFeatures() != null) {
            java.util.Set<String> wanted = new java.util.TreeSet<>(request.disabledFeatures());
            for (String f : wanted) {
                if (!UserSettings.FEATURES.contains(f)) {
                    throw ApiException.outOfRange("disabledFeatures", "Unknown feature: " + f);
                }
            }
            if (!wanted.equals(new java.util.TreeSet<>(settings.getDisabledFeatures()))) {
                if (!settings.isEditingEnabled()) {
                    throw new ApiException(
                            com.dailyforge.common.error.ErrorCode.EDITING_LOCKED,
                            org.springframework.http.HttpStatus.FORBIDDEN,
                            "Editing is off. Turn on \"Enable edit\" in Settings to change this.");
                }
                settings.setDisabledFeatures(wanted);
            }
        }

        // Flush before answering: the version only goes up when the row is written, and the
        // phone sends this version back with its next change. Answering with the old one
        // made every second toggle fail as a "stale" write until the page was reloaded.
        UserSettings saved = settingsRepository.saveAndFlush(settings);
        return SettingsResponse.of(saved);
    }

    private void requireOneOf(String value, Set<String> allowed, String field, String message) {
        if (!allowed.contains(value)) {
            throw ApiException.outOfRange(field, message);
        }
    }
}
