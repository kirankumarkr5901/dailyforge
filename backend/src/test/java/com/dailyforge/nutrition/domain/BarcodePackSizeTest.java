package com.dailyforge.nutrition.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/** Reading a pack's size from Open Food Facts' product fields. No network. */
class BarcodePackSizeTest {

    private final ObjectMapper json = JsonMapper.builder().build();

    private Double pack(String product) {
        return BarcodeLookupService.packSize(json.readTree(product));
    }

    @Test
    void readsGramsAndMillilitres() {
        assertThat(pack("{\"product_quantity\":75,\"product_quantity_unit\":\"g\"}")).isEqualTo(75.0);
        assertThat(pack("{\"product_quantity\":\"124\",\"product_quantity_unit\":\"g\"}")).isEqualTo(124.0);
        assertThat(pack("{\"product_quantity\":250,\"product_quantity_unit\":\"ml\"}")).isEqualTo(250.0);
        assertThat(pack("{\"product_quantity\":37.254}")).isEqualTo(37.25);
    }

    @Test
    void leavesOutMissingOrOddSizes() {
        assertThat(pack("{}")).isNull();
        assertThat(pack("{\"product_quantity\":0,\"product_quantity_unit\":\"g\"}")).isNull();
        assertThat(pack("{\"product_quantity\":6,\"product_quantity_unit\":\"pieces\"}")).isNull();
        assertThat(pack("{\"product_quantity\":50000,\"product_quantity_unit\":\"g\"}")).isNull();
    }
}
