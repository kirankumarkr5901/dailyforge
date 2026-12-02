package com.dailyforge.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Reading Gemini's answer, the fallback model and the daily allowance. No network. */
class GeminiClientTest {

    private final ObjectMapper json = JsonMapper.builder().build();
    private final GeminiClient client = new GeminiClient(new GeminiProperties("test-key", null, null), json);

    @Test
    void readsTheAnswerFromOutputText() {
        var answer = client.answer(json.readTree("{\"output_text\": \"{\\\"a\\\": 1}\"}"));
        assertThat(answer.get("a").asInt()).isEqualTo(1);
    }

    @Test
    void fallsBackToTheModelOutputStepAndDropsCodeFences() {
        var answer = client.answer(json.readTree("""
                {"steps": [
                  {"type": "thought", "content": [{"type": "text", "text": "ignored"}]},
                  {"type": "model_output", "content": [{"type": "text", "text": "```json {\\"a\\": 2} ```"}]}
                ]}
                """));
        assertThat(answer.get("a").asInt()).isEqualTo(2);
    }

    @Test
    void anAnswerThatIsNotJsonIsRefused() {
        assertThatThrownBy(() -> client.answer(json.readTree("{\"output_text\": \"I see rice.\"}")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void eachFeatureHasItsOwnDailyAllowance() {
        UUID user = UUID.randomUUID();
        client.countUse(user, "x", 2, "tries");
        client.countUse(user, "x", 2, "tries");
        client.countUse(user, "y", 2, "tries");
        assertThatThrownBy(() -> client.countUse(user, "x", 2, "tries"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("2 tries");
    }

    /** Unset lists fall back to the defaults: Flash first for meals, Lite for the rest. */
    @Test
    void modelListsDefaultAndAreCleaned() {
        var defaults = new GeminiProperties("k", null, null);
        assertThat(defaults.models()).isEqualTo(GeminiProperties.DEFAULT_MODELS);
        assertThat(defaults.mealModels()).isEqualTo(GeminiProperties.DEFAULT_MEAL_MODELS);
        // Lite only, for meals too (owner decision): the Flash models were too often busy.
        assertThat(defaults.models()).allMatch(m -> m.contains("lite"));
        assertThat(defaults.mealModels()).allMatch(m -> m.contains("lite"));
        var set = new GeminiProperties("k", java.util.List.of(" a ", "", "b", "a"), java.util.List.of(""));
        assertThat(set.models()).containsExactly("a", "b");
        assertThat(set.mealModels()).isEqualTo(GeminiProperties.DEFAULT_MEAL_MODELS);
        assertThat(GeminiClient.retryable(503)).isTrue();
        assertThat(GeminiClient.retryable(429)).isFalse();
        assertThat(GeminiClient.retryable(400)).isFalse();
    }

    /** A Gemini that answers from a script, recording which model each request named. */
    private static final class Scripted extends GeminiClient {
        final java.util.List<String> asked = new java.util.ArrayList<>();
        final java.util.Map<String, java.util.ArrayDeque<Integer>> statuses = new java.util.HashMap<>();

        Scripted(ObjectMapper json, java.util.List<String> models) {
            super(new GeminiProperties("k", models, models), json);
        }

        Scripted answer(String model, Integer... codes) {
            statuses.put(model, new java.util.ArrayDeque<>(java.util.List.of(codes)));
            return this;
        }

        @Override
        Reply post(String body, java.time.Duration timeout) throws Exception {
            String model = body.replaceFirst("(?s).*\"model\":\"([^\"]+)\".*", "$1");
            asked.add(model);
            if (Integer.valueOf(-1).equals(statuses.getOrDefault(model, new java.util.ArrayDeque<>()).peek())) {
                statuses.get(model).poll();
                throw new java.net.http.HttpTimeoutException("request timed out");
            }
            int status = statuses.getOrDefault(model, new java.util.ArrayDeque<>()).isEmpty()
                    ? 200
                    : statuses.get(model).poll();
            if (status == 451) {
                return new Reply(400, "{\"error\":{\"message\":\"User location is not supported for the API use.\"}}");
            }
            return new Reply(status, status == 200 ? "{\"output_text\":\"{\\\"ok\\\":true}\"}" : "{}");
        }

        @Override
        void pauseBeforeRetry() {}
    }

    @Test
    void usedUpModelsHandOverToTheNextAndAreSkippedForAWhile() {
        var g = new Scripted(json, java.util.List.of("flash-a", "flash-b", "lite")).answer("flash-a", 429).answer("flash-b", 429);
        assertThat(g.generate("p", null, null, java.util.Map.of()).path("ok").asBoolean()).isTrue();
        assertThat(g.asked).containsExactly("flash-a", "flash-b", "lite");
        g.asked.clear();
        g.generate("p", null, null, java.util.Map.of());
        assertThat(g.asked).containsExactly("lite");
    }

    @Test
    void aBusyModelHandsOverAtOnceAndIsSkippedNextTime() {
        var g = new Scripted(json, java.util.List.of("a", "b")).answer("a", 503);
        g.generate("p", null, null, java.util.Map.of());
        assertThat(g.asked).containsExactly("a", "b");
        g.asked.clear();
        g.generate("p", null, null, java.util.Map.of());
        assertThat(g.asked).containsExactly("b");
    }

    @Test
    void aHangingModelHandsOverAndOnlyTheLastGetsASecondTry() {
        var g = new Scripted(json, java.util.List.of("a", "b")).answer("a", -1).answer("b", 503);
        g.generate("p", null, null, java.util.Map.of());
        assertThat(g.asked).containsExactly("a", "b", "b");
    }

    @Test
    void whenEveryModelIsUsedUpTheUserHearsSo() {
        var g = new Scripted(json, java.util.List.of("a", "b")).answer("a", 429).answer("b", 429);
        assertThatThrownBy(() -> g.generate("p", null, null, java.util.Map.of()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("allowance");
    }

    @Test
    void aRefusedKeyStopsAtOnce() {
        var g = new Scripted(json, java.util.List.of("a", "b")).answer("a", 401);
        assertThatThrownBy(() -> g.generate("p", null, null, java.util.Map.of())).hasMessageContaining("GEMINI_API_KEY");
        assertThat(g.asked).containsExactly("a");
    }

    @Test
    void withoutAKeyItIsOff() {
        var off = new GeminiClient(new GeminiProperties("  ", null, null), json);
        assertThat(off.enabled()).isFalse();
        assertThatThrownBy(off::requireEnabled).isInstanceOf(ApiException.class);
    }

    @Test
    void aRefusedLocationStopsAtOnceWithAClearMessage() {
        var g = new Scripted(json, java.util.List.of("a", "b", "c")).answer("a", 451);
        assertThatThrownBy(() -> g.generate("p", null, null, java.util.Map.of()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("server's location");
        assertThat(g.asked).containsExactly("a");
    }
}
