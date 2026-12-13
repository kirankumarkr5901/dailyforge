package com.dailyforge.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dailyforge.identity.repo.RefreshTokenRepository;
import com.dailyforge.identity.repo.UserRepository;
import com.dailyforge.run.RunClockTestConfig;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

/** The export's queries and the diet-break endpoints against the real database. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(RunClockTestConfig.class)
@ActiveProfiles("test")
class ExportAndDietBreakIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private RefreshTokenRepository refreshTokens;
    @Autowired private RunClockTestConfig.MutableClock clock;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @BeforeEach
    @AfterEach
    void clean() {
        refreshTokens.deleteAll();
        users.deleteAll();
    }

    private String signUp(String email) throws Exception {
        clock.set(LocalDate.of(2026, 3, 12).atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
        String body = mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"a-long-enough-password","displayName":"T","timeZone":"UTC"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("accessToken").asString();
    }

    @Test
    void exportNeedsSignIn() throws Exception {
        mockMvc.perform(get("/api/v1/export")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/diet-break")).andExpect(status().isUnauthorized());
    }

    @Test
    void exportsEveryAreaAsAWorkbookWithTheUsersOwnRows() throws Exception {
        String access = signUp("export@example.com");
        mockMvc.perform(post("/api/v1/runs")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-03-12\",\"distanceMeters\":5000,\"durationSeconds\":1500,\"type\":\"TEMPO\",\"feltEffort\":2}"))
                .andExpect(status().isCreated());

        byte[] file = mockMvc.perform(get("/api/v1/export").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        Map<String, String> parts = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                parts.put(e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        String book = parts.get("xl/workbook.xml");
        for (String tab : new String[] {"Workouts", "Runs", "Food log", "Weight &amp; measurements", "Scale readings",
                "Steps", "Water", "Habits", "Activities", "Mobility", "Journal", "Points"}) {
            assertThat(book).contains("name=\"" + tab + "\"");
        }
        // Runs is the second tab: the run is there, its id and user id are not.
        String runs = parts.get("xl/worksheets/sheet2.xml");
        assertThat(runs).contains("2026-03-12").contains("<v>5000</v>").contains("Distance meters").doesNotContain("User id");
    }

    @Test
    void analysisExportHasAReadMeADailySummaryAndTheDetail() throws Exception {
        mockMvc.perform(get("/api/v1/export/analysis")).andExpect(status().isUnauthorized());
        String access = signUp("analysis@example.com");
        mockMvc.perform(post("/api/v1/runs")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-03-12\",\"distanceMeters\":5000,\"durationSeconds\":1500,\"type\":\"TEMPO\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/protein/logs")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-03-12\",\"foodName\":\"Paneer\",\"grams\":30,\"kcal\":400}"))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(put("/api/v1/journal/2026-03-12/mood")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mood\":4}"))
                .andExpect(status().isOk());

        byte[] file = mockMvc.perform(get("/api/v1/export/analysis").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        Map<String, String> parts = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                parts.put(e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        String book = parts.get("xl/workbook.xml");
        for (String tab : new String[] {"Read me", "Daily summary", "Workout sets", "Current plan", "Runs", "Activities",
                "Meals", "Body measurements", "Smart scale"}) {
            assertThat(book).contains("name=\"" + tab + "\"");
        }
        assertThat(parts.get("xl/worksheets/sheet1.xml")).contains("strength_volume_kg").contains("est_1rm_kg");
        // One row for 12 March: the run, the meal and the mood side by side, with no ids anywhere.
        String daily = parts.get("xl/worksheets/sheet2.xml");
        assertThat(daily).contains("run_km").contains("2026-03-12").contains("<v>5</v>").contains("<v>400</v>")
                .contains("<v>4</v>").doesNotContain("user_id");
    }

    @Test
    void noBreakIsSuggestedWithoutHistoryAndOneNeedsAWeightToStart() throws Exception {
        String access = signUp("break@example.com");
        mockMvc.perform(get("/api/v1/diet-break").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggest").value(false))
                .andExpect(jsonPath("$.active").doesNotExist());
        mockMvc.perform(post("/api/v1/diet-break/start").header("Authorization", "Bearer " + access))
                .andExpect(status().isBadRequest());
    }

    @Test
    void historyAnswersForEveryMeasureAndPeriod() throws Exception {
        String access = signUp("history@example.com");
        for (String metric : new String[] {"CALORIES", "PROTEIN", "WATER", "STEPS"}) {
            for (String period : new String[] {"DAY", "WEEK", "MONTH"}) {
                mockMvc.perform(get("/api/v1/nutrition/history").param("metric", metric).param("period", period)
                                .header("Authorization", "Bearer " + access))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.points").isArray());
            }
        }
    }

    @Test
    void eachDayIsShownAgainstTheTargetItHadThen() throws Exception {
        String access = signUp("targets@example.com"); // 12 March; the protein target starts at 140 g
        setProtein(access, 150);
        setProtein(access, 155); // a second change the same day replaces the first
        clock.set(LocalDate.of(2026, 3, 15).atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
        setProtein(access, 170);

        String body = mockMvc.perform(get("/api/v1/nutrition/history").param("metric", "PROTEIN").param("period", "DAY")
                        .header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Map<String, Double> byDay = new HashMap<>();
        json.readTree(body).get("points").forEach(p -> byDay.put(p.get("start").asString(), p.get("dailyTarget").asDouble()));

        assertThat(byDay.get("2026-03-11")).isEqualTo(140.0);
        assertThat(byDay.get("2026-03-12")).isEqualTo(155.0);
        assertThat(byDay.get("2026-03-14")).isEqualTo(155.0);
        assertThat(byDay.get("2026-03-15")).isEqualTo(170.0);
    }

    @Test
    void sugarHasAHistoryAgainstTheLimitItHadThen() throws Exception {
        String access = signUp("sugar@example.com"); // 12 March; the sugar limit starts at 50 g
        mockMvc.perform(post("/api/v1/protein/logs")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-03-12\",\"foodName\":\"Cake\",\"kcal\":250,\"sugarG\":32.5}"))
                .andExpect(status().is2xxSuccessful());
        clock.set(LocalDate.of(2026, 3, 15).atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
        mockMvc.perform(put("/api/v1/protein/target")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sugarLimitG\":30}"))
                .andExpect(status().isOk());

        var h = json.readTree(mockMvc.perform(get("/api/v1/nutrition/history").param("metric", "SUGAR").param("period", "DAY")
                        .header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(h.get("unit").asString()).isEqualTo("g");
        assertThat(h.get("targetIsLimit").asBoolean()).isTrue();
        Map<String, tools.jackson.databind.JsonNode> byDay = new HashMap<>();
        h.get("points").forEach(p -> byDay.put(p.get("start").asString(), p));
        assertThat(byDay.get("2026-03-12").get("value").asDouble()).isEqualTo(32.5);
        assertThat(byDay.get("2026-03-12").get("dailyTarget").asDouble()).isEqualTo(50.0);
        assertThat(byDay.get("2026-03-15").get("dailyTarget").asDouble()).isEqualTo(30.0);

        String day = mockMvc.perform(get("/api/v1/protein/day").param("date", "2026-03-12")
                        .header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(day).get("sugarLimitG").asInt()).isEqualTo(50);
    }

    @Test
    void aPastDaysPointsAndViewKeepTheTargetItHadThen() throws Exception {
        String access = signUp("points@example.com"); // 12 March
        setProtein(access, 150);
        logProtein(access, "2026-03-12", 150.0); // reaches 150 g: paid

        clock.set(LocalDate.of(2026, 3, 15).atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600 * 12));
        setProtein(access, 200);
        // Editing the 12th now: 151 g still reaches that day's 150 g, so nothing is taken back.
        logProtein(access, "2026-03-12", 1.0);
        assertThat(jdbc.queryForObject(
                        "SELECT COALESCE(SUM(amount), 0) FROM points_entry WHERE rule_code = 'PROTEIN_TARGET'", Integer.class))
                .isEqualTo(10);

        String day = mockMvc.perform(get("/api/v1/protein/day").param("date", "2026-03-12")
                        .header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(day).get("targetG").asInt()).isEqualTo(150);
    }

    private String logProtein(String access, String date, double grams) throws Exception {
        return mockMvc.perform(post("/api/v1/protein/logs")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + date + "\",\"foodName\":\"Whey\",\"grams\":" + grams + "}"))
                .andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
    }

    private void setProtein(String access, int grams) throws Exception {
        mockMvc.perform(put("/api/v1/protein/target")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetG\":" + grams + "}"))
                .andExpect(status().isOk());
    }
}
