package com.dailyforge.ai;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Groq's OpenAI-style chat API, as the backup to Gemini (owner request). Same contract as
 * {@link GeminiClient#generate}: one prompt, optionally an image, and a JSON schema the
 * answer must follow. Groq has no schema-constrained output on every model, so the schema
 * goes into the prompt and JSON mode keeps the answer to a single object.
 *
 * <p>Each model is tried once, in order; a busy, used-up, unknown or refusing one hands over
 * to the next, and is skipped for a while after. Only what the feature puts in the prompt
 * is sent, never the user's name, email or id.
 */
@Component
public class GroqClient {

    private static final Logger log = LoggerFactory.getLogger(GroqClient.class);
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(25);
    static final Duration WHOLE_READ = Duration.ofSeconds(50);
    private static final Duration REST = Duration.ofMinutes(2);
    private static final Duration UNKNOWN_REST = Duration.ofHours(1);

    private final GroqProperties props;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Map<String, Instant> restingUntil = new ConcurrentHashMap<>();

    public GroqClient(GroqProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
        if (props.enabled()) {
            log.info("Backup AI on at {}. Models: {}; for images: {}", props.url(), props.models(), props.visionModels());
        }
    }

    public boolean enabled() {
        return props.enabled();
    }

    /** Gemini-shaped answer: the JSON object the prompt asked for. */
    public JsonNode generate(String prompt, byte[] image, String mimeType, Map<String, Object> schema) {
        if (image != null) {
            // Groq reads plain JPEG/PNG only, and not huge ones (owner log: "invalid image data").
            image = toJpeg(image, mimeType);
            mimeType = "image/jpeg";
        }
        List<String> models = image == null ? props.models() : props.visionModels();
        List<String> order = models.stream().filter(m -> !resting(m)).toList();
        if (order.isEmpty()) {
            order = models;
        }
        String fullPrompt = prompt + "\n\nReply with only one JSON object, no other text, matching this JSON Schema "
                + "(every listed property is required):\n" + json.writeValueAsString(schema);
        ApiException last = unavailable();
        Instant giveUp = Instant.now().plus(WHOLE_READ);
        for (String model : order) {
            Duration left = Duration.between(Instant.now(), giveUp);
            if (left.compareTo(Duration.ofSeconds(5)) < 0) {
                break;
            }
            try {
                Reply res = post(body(model, fullPrompt, image, mimeType), left.compareTo(REQUEST_TIMEOUT) < 0 ? left : REQUEST_TIMEOUT);
                if (res.status() < 300) {
                    return answer(json.readTree(res.body()));
                }
                log.warn("Groq {} answered {}: {}", model, res.status(),
                        res.body() == null ? "" : res.body().substring(0, Math.min(300, res.body().length())));
                if (res.status() == 401 || res.status() == 403) {
                    throw new ApiException(ErrorCode.CONFLICT, HttpStatus.SERVICE_UNAVAILABLE,
                            "The backup AI key on the server isn't accepted. Check AI_BACKUP_API_KEY.");
                }
                restingUntil.put(model, Instant.now().plus(res.status() == 404 ? UNKNOWN_REST : REST));
                last = res.status() == 429
                        ? new ApiException(ErrorCode.DAILY_CAP_REACHED, HttpStatus.TOO_MANY_REQUESTS,
                                "The free AI allowance is used up for now. Try again later.")
                        : unavailable();
            } catch (ApiException e) {
                if (e.getStatus() == HttpStatus.SERVICE_UNAVAILABLE && e.getMessage().contains("AI_BACKUP_API_KEY")) {
                    throw e;
                }
                last = e; // an answer that isn't the JSON asked for: the next model may do better
            } catch (Exception e) {
                log.warn("Groq call to {} failed: {}", model, e.toString());
                restingUntil.put(model, Instant.now().plus(REST));
                last = unavailable();
            }
        }
        throw last;
    }

    /** Longest side sent to the backup: plenty for a plate or a scale app's numbers. */
    static final int MAX_SIDE = 1600;

    /**
     * The image as a JPEG no larger than {@link #MAX_SIDE} on its longest side. HEIC (many
     * Android gallery photos) can't be read here, so that gets a message saying what to do.
     */
    static byte[] toJpeg(byte[] image, String mimeType) {
        java.awt.image.BufferedImage source;
        try {
            source = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(image));
        } catch (Exception e) {
            source = null;
        }
        if (source == null) {
            String type = mimeType == null ? "" : mimeType.toLowerCase(java.util.Locale.ROOT);
            throw new ApiException(ErrorCode.OUT_OF_RANGE, HttpStatus.BAD_REQUEST,
                    type.contains("hei")
                            ? "This photo is in HEIC format, which the AI can't read right now. Use Take a photo, or screenshot the photo and choose the screenshot."
                            : "The AI couldn't read that picture. Try a photo taken with the camera or a screenshot.");
        }
        int w = source.getWidth();
        int h = source.getHeight();
        double scale = Math.min(1.0, (double) MAX_SIDE / Math.max(w, h));
        int nw = Math.max(1, (int) Math.round(w * scale));
        int nh = Math.max(1, (int) Math.round(h * scale));
        // Drawn onto white: a transparent PNG screenshot would otherwise turn black as a JPEG.
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(nw, nh, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, nw, nh);
            g.drawImage(source, 0, 0, nw, nh, null);
        } finally {
            g.dispose();
        }
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(out, "jpg", bytes);
            return bytes.toByteArray();
        } catch (java.io.IOException e) {
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.BAD_GATEWAY,
                    "The AI couldn't read that picture. Try again.");
        }
    }

    private boolean resting(String model) {
        Instant until = restingUntil.get(model);
        return until != null && Instant.now().isBefore(until);
    }

    /** Groq's HTTP answer. */
    record Reply(int status, String body) {}

    /** One request to Groq; tests stand in for it. */
    Reply post(String body, Duration timeout) throws Exception {
        HttpResponse<String> res = http.send(
                HttpRequest.newBuilder(URI.create(props.url()))
                        .timeout(timeout)
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + props.apiKey())
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        return new Reply(res.statusCode(), res.body());
    }

    String body(String model, String prompt, byte[] image, String mimeType) {
        List<Object> content = new ArrayList<>();
        content.add(Map.of("type", "text", "text", prompt));
        if (image != null) {
            String type = mimeType == null ? "image/jpeg" : mimeType;
            content.add(Map.of("type", "image_url", "image_url",
                    Map.of("url", "data:" + type + ";base64," + Base64.getEncoder().encodeToString(image))));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(Map.of("role", "user", "content", content)));
        body.put("response_format", Map.of("type", "json_object"));
        body.put("temperature", 0.2);
        return json.writeValueAsString(body);
    }

    /** The JSON object the model wrote, from the first choice's message. */
    JsonNode answer(JsonNode completion) {
        String text = completion.path("choices").path(0).path("message").path("content").asString("");
        text = text.strip().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        try {
            JsonNode node = json.readTree(text);
            if (node == null || !node.isObject()) {
                throw new IllegalStateException("not an object");
            }
            return node;
        } catch (Exception e) {
            log.warn("Groq answered something that isn't the expected JSON ({} chars)", text.length());
            throw new ApiException(ErrorCode.CONFLICT, HttpStatus.BAD_GATEWAY,
                    "The AI's answer didn't come through properly. Try again.");
        }
    }

    private static ApiException unavailable() {
        return new ApiException(ErrorCode.CONFLICT, HttpStatus.SERVICE_UNAVAILABLE,
                "Couldn't reach the AI right now. Try again in a minute.");
    }
}
