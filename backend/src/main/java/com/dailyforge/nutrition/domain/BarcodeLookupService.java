package com.dailyforge.nutrition.domain;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.common.error.ErrorCode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Looks a packaged food's barcode up in Open Food Facts, a free, open food database, from
 * the server rather than the phone. Phones were failing the direct call ("could not
 * reach") in ways that could not be reproduced; going through the API the app already
 * reaches removes CORS, security headers and blocking DNS from the picture, and lets the
 * request carry a client name as Open Food Facts asks of apps. Only the barcode is sent.
 */
@Service
public class BarcodeLookupService {

    private static final String USER_AGENT = "nutrition-tracker/1.0 (open-source fitness app)";

    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public BarcodeLookupService(ObjectMapper json) {
        this.json = json;
    }

    /**
     * Values per 100 g (or 100 ml for drinks). {@code servingG} is the product's own serving
     * size and {@code packG} the whole pack's weight or volume, each when it has one.
     */
    public record Product(
            String code,
            String name,
            double proteinG,
            double kcal,
            double fatG,
            double carbsG,
            double fiberG,
            double sugarG,
            Double servingG,
            Double packG) {}

    /** The product, or null when Open Food Facts doesn't know the barcode. */
    public Product lookup(String rawCode) {
        String code = rawCode == null ? "" : rawCode.replaceAll("\\D", "");
        if (code.length() < 8 || code.length() > 14) {
            throw ApiException.outOfRange("code", "A barcode has 8 to 14 digits.");
        }
        JsonNode body;
        try {
            HttpResponse<String> res = http.send(
                    HttpRequest.newBuilder(URI.create("https://world.openfoodfacts.org/api/v2/product/" + code
                                    + ".json?fields=product_name,brands,nutriments,serving_quantity,product_quantity,product_quantity_unit"))
                            .timeout(Duration.ofSeconds(12))
                            .header("User-Agent", USER_AGENT)
                            .header("Accept", "application/json")
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 404) {
                return null;
            }
            if (res.statusCode() >= 300) {
                throw unavailable();
            }
            body = json.readTree(res.body());
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw unavailable();
        }
        if (body.path("status").asInt(0) != 1 || !body.has("product")) {
            return null;
        }
        JsonNode p = body.get("product");
        JsonNode n = p.path("nutriments");
        String brand = p.path("brands").asString("").split(",")[0].trim();
        String name = (brand + " " + p.path("product_name").asString("").trim()).trim();
        double serving = p.path("serving_quantity").asDouble(0);
        Double pack = packSize(p);
        return new Product(
                code,
                name.isEmpty() ? "Product " + code : name.length() > 50 ? name.substring(0, 50) : name,
                n.path("proteins_100g").asDouble(0),
                n.path("energy-kcal_100g").asDouble(0),
                n.path("fat_100g").asDouble(0),
                n.path("carbohydrates_100g").asDouble(0),
                n.path("fiber_100g").asDouble(0),
                n.path("sugars_100g").asDouble(0),
                serving > 0 ? serving : null,
                pack);
    }

    /**
     * The pack's weight in grams (or volume in ml), which Open Food Facts keeps as a plain
     * number next to its unit; null when it's missing, in another unit or not a real size.
     */
    static Double packSize(JsonNode product) {
        double q = product.path("product_quantity").asDouble(0);
        String unit = product.path("product_quantity_unit").asString("g").trim().toLowerCase();
        if (!(unit.isEmpty() || unit.equals("g") || unit.equals("ml")) || q <= 0 || q > 10_000) {
            return null;
        }
        return Math.round(q * 100) / 100.0;
    }

    private static ApiException unavailable() {
        return new ApiException(
                ErrorCode.CONFLICT, HttpStatus.SERVICE_UNAVAILABLE, "Open Food Facts isn't answering right now. Try again in a minute.");
    }
}
