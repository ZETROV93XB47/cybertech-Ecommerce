package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationVatUtilsTest {

    private static final Map<String, Object> BASE = Map.of("userName", "Jane");

    @Test
    @DisplayName("adds the VAT variables to a mutable copy")
    void addsVat() {
        final List<VatBreakdownLine> breakdown = List.of(new VatBreakdownLine(new BigDecimal("20.00"),
                new BigDecimal("100.00"), new BigDecimal("20.00"), new BigDecimal("120.00")));

        final Map<String, Object> all = NotificationVatUtils.withVat(BASE, new BigDecimal("100.00"), new BigDecimal("20.00"), breakdown);

        assertThat(all).containsEntry("userName", "Jane")
                .containsEntry(NotificationVatUtils.TOTAL_EXCL_TAX, new BigDecimal("100.00"))
                .containsEntry(NotificationVatUtils.TOTAL_VAT, new BigDecimal("20.00"))
                .containsEntry(NotificationVatUtils.VAT_BREAKDOWN, breakdown);
        all.put("extra", 1);
        assertThat(BASE).doesNotContainKey("extra");
    }

    @Test
    @DisplayName("an order without frozen VAT, or with half of it, sets no VAT total")
    void missingVat() {
        assertThat(NotificationVatUtils.withVat(BASE, null, null, null)).containsOnlyKeys("userName");
        assertThat(NotificationVatUtils.withVat(BASE, new BigDecimal("100.00"), null, null)).containsOnlyKeys("userName");
    }
}
