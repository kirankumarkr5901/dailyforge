package com.dailyforge.reminder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dailyforge.identity.repo.RefreshTokenRepository;
import com.dailyforge.identity.repo.UserRepository;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Reminders through the HTTP API. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReminderIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private RefreshTokenRepository refreshTokens;
    @Autowired private com.dailyforge.reminder.domain.ReminderService service;

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);
    private String token;

    @BeforeEach
    void signUp() throws Exception {
        clean();
        String body = mockMvc
                .perform(post("/api/v1/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"reminders@example.com","password":"a-long-enough-password","displayName":"T","timeZone":"UTC"}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        token = json.readTree(body).get("accessToken").asString();
    }

    @AfterEach
    void clean() {
        refreshTokens.deleteAll();
        users.deleteAll();
    }

    private JsonNode call(MockHttpServletRequestBuilder b) throws Exception {
        return json.readTree(mockMvc
                .perform(b.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    }

    private JsonNode createDaily(LocalDate start) throws Exception {
        return call(post("/api/v1/reminders").content("""
                {"title":"Water the plants","kind":"DAYS","daysMask":127,"everyWeeks":1,"startDate":"%s","remindAt":"09:00"}
                """.formatted(start))).get("reminders");
    }

    @Test
    void doneOnItsDayPaysAndUndoTakesItBack() throws Exception {
        JsonNode list = createDaily(TODAY);
        JsonNode r = list.get(0);
        assertThat(r.get("repeats").asString()).isEqualTo("Every day");
        assertThat(r.get("dueOn").asString()).isEqualTo(TODAY.toString());
        assertThat(r.get("overdue").asBoolean()).isFalse();
        String id = r.get("id").asString();

        JsonNode done = call(post("/api/v1/reminders/" + id + "/done"));
        assertThat(done.get("points").get("delta").asInt()).isEqualTo(3);
        assertThat(done.get("board").get("reminders").get(0).get("dueOn").isNull()).isTrue();
        assertThat(done.get("board").get("reminders").get(0).get("doneToday").asBoolean()).isTrue();

        JsonNode again = call(post("/api/v1/reminders/" + id + "/done"));
        assertThat(again.get("points").get("delta").asInt()).isZero();

        JsonNode undone = call(delete("/api/v1/reminders/" + id + "/done"));
        assertThat(undone.get("points").get("delta").asInt()).isEqualTo(-3);
        assertThat(undone.get("board").get("reminders").get(0).get("dueOn").asString()).isEqualTo(TODAY.toString());
    }

    @Test
    void aMissedOneCarriesOverAndPaysNothingLate() throws Exception {
        String id = createDaily(TODAY.minusDays(3)).get(0).get("id").asString();
        JsonNode r = call(get("/api/v1/reminders")).get("reminders").get(0);
        assertThat(r.get("dueSince").asString()).isEqualTo(TODAY.minusDays(3).toString());

        JsonNode skipped = call(post("/api/v1/reminders/" + id + "/skip"));
        assertThat(skipped.get("points").get("delta").asInt()).isZero();
        assertThat(skipped.get("board").get("reminders").get(0).get("dueOn").isNull()).isTrue();
        assertThat(skipped.get("board").get("reminders").get(0).get("doneToday").asBoolean()).isFalse();
    }

    @Test
    void anOverdueOneFromAnEarlierDayPaysNothing() throws Exception {
        String id = call(post("/api/v1/reminders").content("""
                {"title":"Pay rent","kind":"ONCE","onDate":"%s","startDate":"%s","remindAt":"08:30"}
                """.formatted(TODAY.minusDays(2), TODAY))).get("reminders").get(0).get("id").asString();
        JsonNode r = call(get("/api/v1/reminders")).get("reminders").get(0);
        assertThat(r.get("overdue").asBoolean()).isTrue();
        assertThat(call(post("/api/v1/reminders/" + id + "/done")).get("points").get("delta").asInt()).isZero();
    }

    @Test
    void aPushIsClaimedOncePerDay() throws Exception {
        java.util.UUID id = java.util.UUID.fromString(createDaily(TODAY).get(0).get("id").asString());
        assertThat(service.claimPush(id, TODAY)).isTrue();
        assertThat(service.claimPush(id, TODAY)).isFalse();
        assertThat(service.claimPush(id, TODAY.plusDays(1))).isTrue();
        assertThat(service.handled(id, TODAY)).isFalse();
        call(post("/api/v1/reminders/" + id + "/done"));
        assertThat(service.handled(id, TODAY)).isTrue();
    }

    @Test
    void editAndDelete() throws Exception {
        String id = createDaily(TODAY).get(0).get("id").asString();
        JsonNode edited = call(put("/api/v1/reminders/" + id).content("""
                {"title":"Deep clean","kind":"MONTH_NTH","nth":2,"weekday":0,"startDate":"%s","remindAt":"10:00"}
                """.formatted(TODAY))).get("reminders");
        assertThat(edited.get(0).get("repeats").asString()).isEqualTo("2nd weekend of every month");
        assertThat(edited.get(0).get("daysMask").isNull()).isTrue();
        assertThat(call(delete("/api/v1/reminders/" + id)).get("reminders")).isEmpty();
        assertThat(call(get("/api/v1/reminders")).get("date").asString()).isEqualTo(TODAY.toString());
    }

    @Test
    void aReminderPaysItsOwnPointsAndDefaultsToThree() throws Exception {
        JsonNode list = call(post("/api/v1/reminders").content("""
                {"title":"Tax filing","kind":"ONCE","onDate":"%s","startDate":"%s","remindAt":"09:00","points":10}
                """.formatted(TODAY, TODAY))).get("reminders");
        assertThat(list.get(0).get("points").asInt()).isEqualTo(10);
        String id = list.get(0).get("id").asString();
        assertThat(call(post("/api/v1/reminders/" + id + "/done")).get("points").get("delta").asInt()).isEqualTo(10);

        assertThat(createDaily(TODAY).findValues("points").stream().map(JsonNode::asInt).toList()).contains(3);

        mockMvc.perform(post("/api/v1/reminders")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"X","kind":"ONCE","onDate":"%s","startDate":"%s","remindAt":"09:00","points":21}
                                """.formatted(TODAY, TODAY)))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void aRuleWithoutDaysIsRefused() throws Exception {
        mockMvc.perform(post("/api/v1/reminders")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"X","kind":"DAYS","daysMask":0,"everyWeeks":1,"startDate":"%s","remindAt":"09:00"}
                                """.formatted(TODAY)))
                .andExpect(status().is4xxClientError());
    }
}
