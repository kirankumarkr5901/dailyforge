package com.dailyforge.nutrition.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.ai.GeminiClient;
import com.dailyforge.ai.GeminiProperties;
import com.dailyforge.common.error.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Turning Gemini's answer into dishes, and refusing input before anything is sent. No network. */
class MealPhotoServiceTest {

    private final ObjectMapper json = JsonMapper.builder().build();
    private final MealPhotoService service =
            new MealPhotoService(new GeminiClient(new GeminiProperties("test-key", null, null), json));

    @Test
    void readsTheDishesKeepingOneDecimal() {
        var dishes = MealPhotoService.dishes(json.readTree("""
                {"dishes":[{"name":"Dal tadka","portionG":150,"proteinG":9.4,"kcal":180,"fatG":6,"carbsG":22,"fiberG":5,"sugarG":2,"note":"  One bowl, about 150 g.\\n Tadka with ~1 tsp ghee. "}]}
                """));
        assertThat(dishes).containsExactly(new MealPhotoService.Dish("Dal tadka", 150, 9.4, 180, 6, 22, 5, 2, "One bowl, about 150 g. Tadka with ~1 tsp ghee."));
    }

    @Test
    void clampsToTheAppsLimitsAndSkipsNamelessDishes() {
        var dishes = MealPhotoService.dishes(json.readTree("""
                {"dishes":[{"name":"Feast","portionG":900,"proteinG":250,"kcal":5000,"fatG":-3,"carbsG":80,"fiberG":4,"sugarG":10},
                           {"name":"  ","portionG":1}]}
                """));
        assertThat(dishes).containsExactly(new MealPhotoService.Dish("Feast", 900, 200, 3000, 0, 80, 4, 10, ""));
    }

    @Test
    void onlyAJpegIsSent() {
        assertThatThrownBy(() -> service.analyze(UUID.randomUUID(), "aGVsbG8gd29ybGQ="))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("JPEG");
        assertThatThrownBy(() -> service.analyze(UUID.randomUUID(), "not base64 at all!"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void aDescriptionMustSaySomethingAndNotTooMuch() {
        assertThatThrownBy(() -> service.describe(UUID.randomUUID(), "   ")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.describe(UUID.randomUUID(), "a".repeat(MealPhotoService.MAX_DESCRIPTION + 1)))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void aPhotoNoteGoesInBetweenMarkersAndTooLongIsRefused() {
        assertThat(MealPhotoService.photoPrompt("  ")).isEqualTo(MealPhotoService.PHOTO_PROMPT);
        assertThat(MealPhotoService.photoPrompt(" cooked in 1 tbsp oil "))
                .startsWith(MealPhotoService.PHOTO_PROMPT)
                .endsWith("\n<<<\ncooked in 1 tbsp oil\n>>>");
        assertThatThrownBy(() -> service.analyze(UUID.randomUUID(), "aGVsbG8=", "a".repeat(MealPhotoService.MAX_PHOTO_NOTE + 1)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("note");
    }

    /** Gallery photos the phone can't shrink (HEIC on many Android phones) go as they are. */
    @Test
    void recognisesTheImageTypesGeminiReads() {
        byte[] heic = new byte[] {0, 0, 0, 24, 'f', 't', 'y', 'p', 'h', 'e', 'i', 'c'};
        byte[] png = new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        byte[] webp = new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'};
        assertThat(MealPhotoService.imageType(heic)).isEqualTo("image/heic");
        assertThat(MealPhotoService.imageType(png)).isEqualTo("image/png");
        assertThat(MealPhotoService.imageType(webp)).isEqualTo("image/webp");
        assertThat(MealPhotoService.imageType(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})).isEqualTo("image/jpeg");
        assertThat(MealPhotoService.imageType("hello world".getBytes())).isNull();
        assertThat(MealPhotoService.decodePhoto(java.util.Base64.getEncoder().encodeToString(heic)).mimeType())
                .isEqualTo("image/heic");
    }
}
