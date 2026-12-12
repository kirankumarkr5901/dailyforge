package com.dailyforge.insight.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Fun idea 2: the largest unit that fits at least once. */
class FunUnitsTest {

    @Test
    void unitsPickTheLargestThatFits() {
        assertThat(FunService.inUnits(16000, FunService.WEIGHTS)).isEqualTo("1.3 city buses");
        assertThat(FunService.inUnits(5000, FunService.WEIGHTS)).isEqualTo("an elephant");
        assertThat(FunService.inUnits(15, FunService.WEIGHTS)).isEqualTo("0.5 golden retrievers");
        assertThat(FunService.inUnits(150, FunService.DISTANCES)).isEqualTo("a trip from Bengaluru to Mysuru");
    }
}
