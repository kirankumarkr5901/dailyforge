package com.dailyforge.nutrition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dailyforge.common.error.ApiException;
import com.dailyforge.nutrition.domain.BarcodeFoodService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class BarcodeLabelTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void aReadLabelBecomesPer100gValuesWithEmptyGramsLeftOut() throws Exception {
        var p = BarcodeFoodService.label("8901063362703", json.readTree("""
                {"name":"Britannia Cake Gobbles","proteinG":5.234,"kcal":421.04,"fatG":19.5,"carbsG":55.1,
                 "fiberG":0,"sugarG":31,"servingG":0,"packG":60,"readable":true}
                """));
        assertThat(p.name()).isEqualTo("Britannia Cake Gobbles");
        assertThat(p.proteinG()).isEqualTo(5.23);
        assertThat(p.kcal()).isEqualTo(421.0);
        assertThat(p.servingG()).isNull();
        assertThat(p.packG()).isEqualTo(60.0);
    }

    @Test
    void aPhotoWithNoReadableTableAsksForAnother() throws Exception {
        assertThatThrownBy(() -> BarcodeFoodService.label("8901063362703", json.readTree("""
                {"name":"","proteinG":0,"kcal":0,"fatG":0,"carbsG":0,"fiberG":0,"sugarG":0,
                 "servingG":0,"packG":0,"readable":false}
                """))).isInstanceOf(ApiException.class);
    }
}
