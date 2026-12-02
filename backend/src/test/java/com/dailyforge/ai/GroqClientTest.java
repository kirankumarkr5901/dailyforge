package com.dailyforge.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** The Groq backup, and Gemini handing over to it. No network. */
class GroqClientTest {

    private final ObjectMapper json = JsonMapper.builder().build();

    /** A Groq that answers from a script, recording the model and body of each request. */
    static final class FakeGroq extends GroqClient {
        final List<String> asked = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();
        final Map<String, ArrayDeque<Integer>> statuses = new HashMap<>();
        String content = "{\"ok\":true}";

        FakeGroq(ObjectMapper json, List<String> text, List<String> vision) {
            super(new GroqProperties("gsk_test", null, text, vision), json);
        }

        FakeGroq answer(String model, Integer... codes) {
            statuses.put(model, new ArrayDeque<>(List.of(codes)));
            return this;
        }

        @Override
        Reply post(String body, Duration timeout) {
            String model = body.replaceFirst("(?s).*\"model\":\"([^\"]+)\".*", "$1");
            asked.add(model);
            bodies.add(body);
            var q = statuses.getOrDefault(model, new ArrayDeque<>());
            int status = q.isEmpty() ? 200 : q.poll();
            String reply = status == 200
                    ? "{\"choices\":[{\"message\":{\"content\":" + JsonMapper.builder().build().writeValueAsString(content) + "}}]}"
                    : "{}";
            return new Reply(status, reply);
        }
    }

    @Test
    void textGoesToTheTextModelsAndImagesToTheVisionOnesWithTheSchemaInThePrompt() {
        var groq = new FakeGroq(json, List.of("text-a"), List.of("vision-a"));
        assertThat(groq.generate("Say ok", null, null, Map.of("type", "object")).path("ok").asBoolean()).isTrue();
        assertThat(groq.asked).containsExactly("text-a");
        assertThat(groq.bodies.get(0)).contains("JSON Schema").contains("json_object");

        groq.generate("Read this", png(2400, 1200), "image/png", Map.of());
        assertThat(groq.asked).containsExactly("text-a", "vision-a");
        assertThat(groq.bodies.get(1)).contains("data:image/jpeg;base64,");
    }

    @Test
    void aBusyOrUnknownModelHandsOverAndFencedJsonIsRead() {
        var groq = new FakeGroq(json, List.of("a", "b"), List.of("v")).answer("a", 429);
        groq.content = "```json\n{\"ok\":true}\n```";
        assertThat(groq.generate("p", null, null, Map.of()).path("ok").asBoolean()).isTrue();
        assertThat(groq.asked).containsExactly("a", "b");
    }

    @Test
    void aRefusedKeyStopsAndSaysWhich() {
        var groq = new FakeGroq(json, List.of("a", "b"), List.of("v")).answer("a", 401);
        assertThatThrownBy(() -> groq.generate("p", null, null, Map.of())).hasMessageContaining("AI_BACKUP_API_KEY");
        assertThat(groq.asked).containsExactly("a");
    }

    /** Gemini refusing the server's location every time. */
    static final class BlockedGemini extends GeminiClient {
        int calls = 0;

        BlockedGemini(ObjectMapper json) {
            super(new GeminiProperties("k", List.of("g"), List.of("g")), json);
        }

        @Override
        Reply post(String body, Duration timeout) {
            calls++;
            return new Reply(400, "{\"error\":{\"message\":\"User location is not supported for the API use.\"}}");
        }
    }

    @Test
    void aBlockedGeminiHandsOverToGroqAndIsSkippedForAWhile() {
        var gemini = new BlockedGemini(json);
        var groq = new FakeGroq(json, List.of("text-a"), List.of("vision-a"));
        gemini.setBackup(groq);

        assertThat(gemini.generate("p", null, Map.of()).path("ok").asBoolean()).isTrue();
        assertThat(gemini.calls).isEqualTo(1);
        // Next time Gemini isn't even asked: straight to the backup.
        gemini.generate("p", null, Map.of());
        assertThat(gemini.calls).isEqualTo(1);
        assertThat(groq.asked).containsExactly("text-a", "text-a");
    }

    @Test
    void withoutABackupTheLocationMessageStays() {
        var gemini = new BlockedGemini(json);
        assertThatThrownBy(() -> gemini.generate("p", null, Map.of()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("server's location");
    }

    @Test
    void onlyAGroqKeyStillTurnsTheAiOn() {
        var gemini = new GeminiClient(new GeminiProperties("", null, null), json);
        assertThat(gemini.enabled()).isFalse();
        var groq = new FakeGroq(json, List.of("text-a"), List.of("vision-a"));
        gemini.setBackup(groq);
        assertThat(gemini.enabled()).isTrue();
        assertThat(gemini.generate("p", null, Map.of()).path("ok").asBoolean()).isTrue();
    }

    /** A real PNG of the given size, with a transparent corner like a screenshot can have. */
    static byte[] png(int w, int h) {
        try {
            var img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            var out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void imagesGoAsJpegNoLargerThan1600AndHeicGetsAClearMessage() throws Exception {
        byte[] jpeg = GroqClient.toJpeg(png(2400, 1200), "image/png");
        var read = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(jpeg));
        assertThat(read.getWidth()).isEqualTo(1600);
        assertThat(read.getHeight()).isEqualTo(800);
        assertThat(jpeg[0] & 0xFF).isEqualTo(0xFF); // JPEG starts FF D8
        assertThat(jpeg[1] & 0xFF).isEqualTo(0xD8);

        // Bytes ImageIO can't read, labelled HEIC: say what to do instead.
        assertThatThrownBy(() -> GroqClient.toJpeg(new byte[] {0, 0, 0, 24, 'f', 't', 'y', 'p'}, "image/heic"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("HEIC");
    }
}
