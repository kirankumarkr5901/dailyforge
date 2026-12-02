package com.dailyforge.ai;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Google Gemini (free tier), shared by every AI feature: one prompt, optionally a JPEG,
 * and a JSON schema the answer must follow. Only what the feature puts in the prompt is
 * sent: never the user's name, email or id.
 *
 * <p>Gemini answers 503 when a model is overloaded, and free-tier calls are turned away
 * first; each model also has its own small free allowance. So each call walks a list of
 * models (see {@link GeminiProperties}), moving on when one is busy or used up. Each user also has a daily allowance per feature, so one runaway phone
 * can't use up the project's shared free quota.
 */
@Component
public class GeminiClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiClient.class);
    private static final String ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions";
    /** How long one request may take; a healthy answer comes well inside it. */
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(25);
    /** Less time than this left: not worth starting another request. */
    static final Duration MIN_REQUEST = Duration.ofSeconds(5);
    /** After this, no new model is asked: the user hears "busy" instead of waiting on. */
    static final Duration WHOLE_READ = Duration.ofSeconds(60);
    /** How long a busy or hanging model is skipped; demand spikes usually pass by then. */
    private static final Duration BUSY_REST = Duration.ofMinutes(2);
    /** How long a model out of free allowance is skipped; a per-minute limit clears by then. */
    private static final Duration QUOTA_REST = Duration.ofMinutes(1);
    /** How long a model code Gemini doesn't know is skipped (a typo in GEMINI_MODELS, a retired model). */
    private static final Duration UNKNOWN_REST = Duration.ofHours(1);

    private final GeminiProperties props;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final Map<String, AtomicInteger> usedToday = new ConcurrentHashMap<>();

    /** Who may use AI (owner request: invite-only); everyone until the server sets a list. */
    private java.util.function.Predicate<UUID> access = userId -> true;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAccess(AiAccess aiAccess) {
        this.access = aiAccess::allows;
    }

    /** Whether this person may use the AI features at all. */
    public boolean allowedFor(UUID userId) {
        return access.test(userId);
    }

    /** Set up on this server, and this person may use it: for AI that runs on its own. */
    public boolean enabledFor(UUID userId) {
        return enabled() && allowedFor(userId);
    }

    public GeminiClient(GeminiProperties props, ObjectMapper json) {
        this.props = props;
        this.json = json;
        if (props.enabled()) {
            // Which models each kind of request walks, so a setting that didn't take is visible.
            log.info("Gemini models: {}; for meals: {}", props.models(), props.mealModels());
        }
    }

    /** The backup AI (owner request: Groq, free), used when Gemini can't answer. */
    private GroqClient backup;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setBackup(GroqClient groq) {
        this.backup = groq;
    }

    private boolean backupOn() {
        return backup != null && backup.enabled();
    }

    /** Until when Gemini is skipped because Google refused the server's location. */
    private volatile Instant geminiBlockedUntil = Instant.MIN;
    static final Duration LOCATION_REST = Duration.ofMinutes(10);

    /** Some AI is set up: Gemini, or the Groq backup. */
    public boolean enabled() {
        return props.enabled() || backupOn();
    }

    /** Off without any key: the feature says so instead of failing. */
    public void requireEnabled() {
        if (!enabled()) {
            throw new ApiException(
                    ErrorCode.CONFLICT, HttpStatus.SERVICE_UNAVAILABLE, "AI features aren't set up on this server yet.");
        }
    }

    /**
     * Counts one use of {@code feature} for the user today and refuses past
     * {@code dailyLimit}, with {@code what} naming it in the message ("meal photos").
     */
    public void countUse(UUID userId, String feature, int dailyLimit, String what) {
        // Every AI request counts its use first, so this one check covers them all.
        if (!allowedFor(userId)) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN,
                    HttpStatus.FORBIDDEN,
                    "AI features are invite-only. Ask the app's owner for access.");
        }
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        usedToday.keySet().removeIf(k -> !k.endsWith(today));
        int used = usedToday.computeIfAbsent(userId + "|" + feature + "|" + today, k -> new AtomicInteger()).incrementAndGet();
        if (used > dailyLimit) {
            throw new ApiException(
                    ErrorCode.DAILY_CAP_REACHED,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "That's " + dailyLimit + " " + what + " today. Try again tomorrow.");
        }
    }

    /** The answer as JSON, shaped by {@code schema}. {@code jpeg} may be null. */
    public JsonNode generate(String prompt, byte[] jpeg, Map<String, Object> schema) {
        return generate(prompt, jpeg, "image/jpeg", schema);
    }

    /** As above, for an image of any type Gemini reads (JPEG, PNG, WebP, HEIC, HEIF). */
    public JsonNode generate(String prompt, byte[] image, String mimeType, Map<String, Object> schema) {
        return generate(props.models(), prompt, image, mimeType, schema);
    }

    /** For reading a meal: its own model list (Lite only by default), set apart on the server. */
    public JsonNode generateMeal(String prompt, byte[] image, String mimeType, Map<String, Object> schema) {
        return generate(props.mealModels(), prompt, image, mimeType, schema);
    }

    /**
     * Tries each model in order, skipping ones that were just busy, used up or unknown. A
     * busy, hanging, used-up (429), unknown (404) or refusing (400) model hands over to the
     * next straight away; only the last one gets a second try after a short pause. Nothing
     * new is started after {@link #WHOLE_READ}. The last problem is what the user hears.
     */
    private JsonNode generate(
            List<String> models, String prompt, byte[] image, String mimeType, Map<String, Object> schema) {
        requireEnabled();
        String type = mimeType == null ? "image/jpeg" : mimeType;
        boolean tryGemini = props.enabled() && Instant.now().isAfter(geminiBlockedUntil);
        if (tryGemini) {
            try {
                return walkGemini(models, prompt, image, type, schema);
            } catch (ApiException e) {
                if (!backupOn()) {
                    throw e;
                }
                // Blocked, busy, used up or a bad answer: the backup gets the same request.
                log.info("Gemini couldn't answer ({}); asking the Groq backup", e.getMessage());
            }
        }
        if (backupOn()) {
            return backup.generate(prompt, image, type, schema);
        }
        throw locationRefusedError();
    }

    private JsonNode walkGemini(
            List<String> models, String prompt, byte[] image, String type, Map<String, Object> schema) {
        List<String> order = models.stream().filter(m -> !resting(m)).toList();
        if (order.isEmpty()) {
            order = models; // all resting: ask anyway rather than refuse unasked
        }
        ApiException last = unavailable();
        Instant giveUp = Instant.now().plus(WHOLE_READ);
        for (int i = 0; i < order.size(); i++) {
            String model = order.get(i);
            // Only the last model left gets a second try: before it, the next model is quicker
            // than waiting on a busy one (owner-reported: a meal read took minutes).
            int tries = i == order.size() - 1 ? 2 : 1;
            for (int attempt = 0; attempt < tries; attempt++) {
                if (attempt > 0) {
                    pauseBeforeRetry();
                }
                // Each request gets only what's left of the minute, so the whole read stays
                // inside it instead of starting a full 25 s wait at second 59.
                Duration left = Duration.between(Instant.now(), giveUp);
                if (left.compareTo(MIN_REQUEST) < 0) {
                    throw last;
                }
                Outcome o = call(model, prompt, image, type, schema, left.compareTo(REQUEST_TIMEOUT) < 0 ? left : REQUEST_TIMEOUT);
                if (o.interaction() != null) {
                    return answer(o.interaction());
                }
                last = o.error();
                if (!o.retry()) {
                    break;
                }
            }
        }
        throw last;
    }

    /** A model's answer, or why not and whether the same model is worth another try. */
    private record Outcome(JsonNode interaction, ApiException error, boolean retry) {}

    /**
     * Models just found busy, hanging, out of allowance or unknown, and until when to skip
     * them, so each meal read doesn't first wait on every troubled Flash model.
     */
    private final Map<String, Instant> restingUntil = new ConcurrentHashMap<>();

    private boolean resting(String model) {
        Instant until = restingUntil.get(model);
        return until != null && Instant.now().isBefore(until);
    }

    /** Gemini's HTTP answer. */
    record Reply(int status, String body) {}

    /** One request to Gemini; tests stand in for it. */
    Reply post(String requestBody, Duration timeout) throws Exception {
        HttpResponse<String> res = http.send(
                HttpRequest.newBuilder(URI.create(ENDPOINT))
                        .timeout(timeout)
                        .header("Content-Type", "application/json")
                        .header("x-goog-api-key", props.apiKey())
                        .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        return new Reply(res.statusCode(), res.body());
    }

    /** The pause before a busy model's second try; tests make it instant. */
    void pauseBeforeRetry() {
        pause(1500);
    }

    private Outcome call(
            String model, String prompt, byte[] image, String mimeType, Map<String, Object> schema, Duration timeout) {
        try {
            Reply res = post(requestBody(model, prompt, image, mimeType, schema), timeout);
            int status = res.status();
            if (status < 300) {
                return new Outcome(json.readTree(res.body()), null, false);
            }
            log.info("Gemini {} answered {}", model, status);
            ApiException error = failure(status, res.body());
            if (locationRefused(status, res.body())) {
                geminiBlockedUntil = Instant.now().plus(LOCATION_REST);
            }
            if (status == 401 || status == 403 || locationRefused(status, res.body())) {
                // The key, or where the server is: no other model will take it either.
                throw error;
            }
            if (status == 429) {
                restingUntil.put(model, Instant.now().plus(QUOTA_REST));
            } else if (status == 404) {
                restingUntil.put(model, Instant.now().plus(UNKNOWN_REST));
            } else if (retryable(status)) {
                restingUntil.put(model, Instant.now().plus(BUSY_REST));
            }
            return new Outcome(null, error, retryable(status));
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Gemini call to {} failed: {}", model, e.toString());
            restingUntil.put(model, Instant.now().plus(BUSY_REST));
            return new Outcome(null, unavailable(), true);
        }
    }

    private String requestBody(String model, String prompt, byte[] image, String mimeType, Map<String, Object> schema)
            throws Exception {
        List<Object> input = new ArrayList<>();
        input.add(Map.of("type", "text", "text", prompt));
        if (image != null) {
            input.add(Map.of("type", "image", "mime_type", mimeType, "data", Base64.getEncoder().encodeToString(image)));
        }
        return json.writeValueAsString(Map.of(
                "model", model,
                "input", input,
                "response_format", Map.of("type", "text", "mime_type", "application/json", "schema", schema)));
    }

    /** The JSON the model wrote: in output_text, or in the model_output steps. */
    JsonNode answer(JsonNode interaction) {
        String text = interaction.path("output_text").asString("");
        if (text.isBlank()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode step : interaction.path("steps")) {
                if ("model_output".equals(step.path("type").asString(""))) {
                    for (JsonNode content : step.path("content")) {
                        if ("text".equals(content.path("type").asString(""))) {
                            sb.append(content.path("text").asString(""));
                        }
                    }
                }
            }
            text = sb.toString();
        }
        text = text.strip().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        try {
            return json.readTree(text);
        } catch (Exception e) {
            log.warn("Gemini answered something that isn't the expected JSON ({} chars)", text.length());
            throw new ApiException(
                    ErrorCode.CONFLICT, HttpStatus.BAD_GATEWAY, "The AI's answer didn't come through properly. Try again.");
        }
    }

    /** Overloaded or a passing server error: worth another try. */
    static boolean retryable(int status) {
        return status == 500 || status == 502 || status == 503 || status == 504;
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static ApiException failure(int status, String body) {
        // The error body is Google's, never the user's; its first part says what went wrong.
        log.warn("Gemini answered {}: {}", status, body == null ? "" : body.substring(0, Math.min(300, body.length())));
        if (status == 429) {
            return new ApiException(
                    ErrorCode.DAILY_CAP_REACHED,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "The free AI allowance is used up for now. Try again later.");
        }
        if (status == 401 || status == 403) {
            return new ApiException(
                    ErrorCode.CONFLICT, HttpStatus.SERVICE_UNAVAILABLE, "The AI key on the server isn't accepted. Check GEMINI_API_KEY.");
        }
        if (retryable(status)) {
            return new ApiException(
                    ErrorCode.CONFLICT, HttpStatus.SERVICE_UNAVAILABLE, "Gemini is busy right now. Try again in a minute.");
        }
        if (locationRefused(status, body)) {
            // Google serves the API only from some countries, judged by the server's address.
            log.error("Gemini refuses this server's location; AI features are off until it's served from a supported region");
            return new ApiException(
                    ErrorCode.CONFLICT,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "The AI isn't available from the server's location right now. Try again later.");
        }
        if (status == 400) {
            // Reached Gemini, which refused the request itself: not a connection problem.
            return new ApiException(
                    ErrorCode.CONFLICT, HttpStatus.BAD_GATEWAY, "The AI refused this request. Please report it; the server log has the reason.");
        }
        return unavailable();
    }

    /** What the user hears while Gemini is skipped for its location and there's no backup. */
    private static ApiException locationRefusedError() {
        return new ApiException(
                ErrorCode.CONFLICT,
                HttpStatus.SERVICE_UNAVAILABLE,
                "The AI isn't available from the server's location right now. Try again later.");
    }

    /** Google's "User location is not supported": the same for every model, so stop at once. */
    static boolean locationRefused(int status, String body) {
        return (status == 400 || status == 403) && body != null && body.toLowerCase(java.util.Locale.ROOT).contains("location is not supported");
    }

    private static ApiException unavailable() {
        return new ApiException(
                ErrorCode.CONFLICT, HttpStatus.SERVICE_UNAVAILABLE, "Couldn't reach the AI right now. Try again in a minute.");
    }

    // ------------------------------------------------------------------ schema helpers

    public static Map<String, Object> string() {
        return Map.of("type", "string");
    }

    public static Map<String, Object> integer() {
        return Map.of("type", "integer");
    }

    public static Map<String, Object> enumOf(List<String> values) {
        return Map.of("type", "string", "enum", values);
    }

    /**
     * A list with no length limit in the schema. Gemini refuses schemas it finds too
     * complex, and a long maxItems over objects is one way to get there: the meal list at
     * 40 was refused (owner-reported: meal photos stopped working).
     */
    public static Map<String, Object> arrayOf(Map<String, Object> items) {
        return Map.of("type", "array", "items", items);
    }

    public static Map<String, Object> array(Map<String, Object> items, int maxItems) {
        return Map.of("type", "array", "maxItems", maxItems, "items", items);
    }

    /** An object whose listed properties are all required. */
    public static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "properties", properties, "required", List.copyOf(properties.keySet()));
    }
}
