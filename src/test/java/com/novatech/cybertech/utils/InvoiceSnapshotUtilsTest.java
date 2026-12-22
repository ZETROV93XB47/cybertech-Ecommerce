package com.novatech.cybertech.utils;

import org.springframework.test.util.ReflectionTestUtils;
import com.novatech.cybertech.dto.data.ReturnRefundLineAmount;
import com.novatech.cybertech.dto.data.ReturnRefund;
import com.novatech.cybertech.config.InvoiceProperties;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.OrderItemEntity;
import com.novatech.cybertech.entities.valueObjects.CurrencyCode;
import com.novatech.cybertech.entities.valueObjects.InvoiceBuyer;
import com.novatech.cybertech.entities.valueObjects.InvoiceLine;
import com.novatech.cybertech.entities.valueObjects.InvoiceSeller;
import com.novatech.cybertech.entities.valueObjects.Money;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import com.novatech.cybertech.fixtures.builders.OrderEntityBuilder;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.fixtures.builders.UserEntityBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("InvoiceSnapshotUtils — what an invoice copies from its order")
class InvoiceSnapshotUtilsTest {

    private static OrderItemEntity item(final String name, final String unitPrice, final int quantity, final String rate) {
        final BigDecimal price = new BigDecimal(unitPrice);
        return OrderItemEntity.builder()
                .productName(name)
                .unitPrice(price)
                .quantity(quantity)
                .subtotal(price.multiply(BigDecimal.valueOf(quantity)))
                .vatRate(rate == null ? null : new BigDecimal(rate))
                .build();
    }

    private static OrderEntity order(final List<OrderItemEntity> items, final String shipping) {
        return OrderEntityBuilder.aValidOrderBuilder()
                .orderItemEntities(new ArrayList<>(items))
                .shippingCost(shipping == null ? null : new BigDecimal(shipping))
                .build();
    }

    @Test
    @DisplayName("product lines before discount, HT derived per line, then the shipping at the main rate")
    void linesWithShipping() {
        final OrderEntity order = order(List.of(item("Laptop", "1200.00", 1, "20.00"), item("Livre", "10.55", 2, "5.50")), "6.00");

        final List<InvoiceLine> lines = InvoiceSnapshotUtils.linesOf(order);

        assertThat(lines).containsExactly(
                new InvoiceLine("Laptop", 1, new BigDecimal("1000.00"), new BigDecimal("1200.00"), new BigDecimal("20.00"),
                        new BigDecimal("1000.00"), new BigDecimal("1200.00")),
                new InvoiceLine("Livre", 2, new BigDecimal("10.00"), new BigDecimal("10.55"), new BigDecimal("5.50"),
                        new BigDecimal("20.00"), new BigDecimal("21.10")),
                new InvoiceLine("Livraison DHL STANDARD", 1, new BigDecimal("5.00"), new BigDecimal("6.00"), new BigDecimal("20.00"),
                        new BigDecimal("5.00"), new BigDecimal("6.00")));
    }

    @Test
    @DisplayName("store credit paid: copied for the invoice; none or 0: null (nothing printed)")
    void paidByStoreCredit() {
        assertThat(InvoiceSnapshotUtils.paidByStoreCreditOf(OrderEntity.builder().storeCreditAmount(new BigDecimal("500.00")).build()))
                .isEqualByComparingTo("500.00");
        assertThat(InvoiceSnapshotUtils.paidByStoreCreditOf(OrderEntity.builder().storeCreditAmount(BigDecimal.ZERO).build())).isNull();
        assertThat(InvoiceSnapshotUtils.paidByStoreCreditOf(OrderEntity.builder().build())).isNull();
    }

    @Test
    @DisplayName("free or unknown shipping: no shipping line")
    void noShippingLine() {
        assertThat(InvoiceSnapshotUtils.linesOf(order(List.of(item("A", "10.00", 1, "20.00")), "0.00"))).hasSize(1);
        assertThat(InvoiceSnapshotUtils.linesOf(order(List.of(item("A", "10.00", 1, "20.00")), null))).hasSize(1);
    }

    @Test
    @DisplayName("designation falls back to the product's current name, then null; a null rate is the default 20 %")
    void designationAndRateFallbacks() {
        final OrderItemEntity legacy = item(null, "12.00", 1, null);
        legacy.setProductEntity(ProductEntityBuilder.aValidProductBuilder().name("Current name").build());
        final OrderItemEntity orphan = item(null, "12.00", 1, null);

        final List<InvoiceLine> lines = InvoiceSnapshotUtils.linesOf(order(List.of(legacy, orphan), null));

        assertThat(lines.get(0).designation()).isEqualTo("Current name");
        assertThat(lines.get(0).vatRate()).isEqualByComparingTo("20.00");
        assertThat(lines.get(1).designation()).isNull();
    }

    @Test
    @DisplayName("main rate: largest product amount, the highest rate on a tie, default without lines")
    void mainRate() {
        assertThat(InvoiceSnapshotUtils.mainRateOf(List.of(item("A", "10.00", 1, "5.50"), item("B", "30.00", 1, "20.00"))))
                .isEqualByComparingTo("20.00");
        assertThat(InvoiceSnapshotUtils.mainRateOf(List.of(item("A", "50.00", 1, "5.50"), item("B", "30.00", 1, "20.00"))))
                .isEqualByComparingTo("5.50");
        assertThat(InvoiceSnapshotUtils.mainRateOf(List.of(item("A", "30.00", 1, "5.50"), item("B", "30.00", 1, "20.00"))))
                .isEqualByComparingTo("20.00");
        assertThat(InvoiceSnapshotUtils.mainRateOf(List.of())).isEqualByComparingTo("20.00");
    }

    @Test
    @DisplayName("buyer: account name and delivery address; placeholder name without user")
    void buyer() {
        final OrderEntity order = order(List.of(), null);
        order.setUserEntity(UserEntityBuilder.aValidUserBuilder().firstName("Hélène").lastName("Dupré").build());

        assertThat(InvoiceSnapshotUtils.buyerOf(order)).isEqualTo(new InvoiceBuyer("Hélène Dupré", "1 rue de Test", "75001", "Paris", "FR"));

        final OrderEntity anonymous = order(List.of(), null);
        anonymous.setShippingAddress(null);
        assertThat(InvoiceSnapshotUtils.buyerOf(anonymous)).isEqualTo(new InvoiceBuyer("Client", null, null, null, null));

        final OrderEntity blankName = order(List.of(), null);
        blankName.setUserEntity(UserEntityBuilder.aValidUserBuilder().firstName(" ").lastName(null).build());
        assertThat(InvoiceSnapshotUtils.buyerOf(blankName).name()).isEqualTo("Client");
    }

    @Test
    @DisplayName("discount label: campaign key, loyalty reward, none without amount")
    void discountLabel() {
        final OrderEntity campaign = order(List.of(), null);
        campaign.setDiscountKey("BLACK_FRIDAY");
        campaign.setDiscountAmount(new BigDecimal("10.00"));
        assertThat(InvoiceSnapshotUtils.discountLabelOf(campaign)).isEqualTo("BLACK_FRIDAY");

        final OrderEntity loyalty = order(List.of(), null);
        loyalty.setDiscountKey("LOYALTY_GOLD");
        loyalty.setLoyaltyTierKey("GOLD");
        loyalty.setDiscountAmount(new BigDecimal("25.00"));
        assertThat(InvoiceSnapshotUtils.discountLabelOf(loyalty)).isEqualTo("Récompense fidélité GOLD");

        final OrderEntity none = order(List.of(), null);
        none.setDiscountAmount(BigDecimal.ZERO);
        assertThat(InvoiceSnapshotUtils.discountLabelOf(none)).isNull();
        none.setDiscountAmount(null);
        assertThat(InvoiceSnapshotUtils.discountLabelOf(none)).isNull();
        assertThat(InvoiceSnapshotUtils.discountAmountOf(none)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("VAT per rate: the order's frozen breakdown, recomputed only when missing")
    void vatBreakdown() {
        final List<VatBreakdownLine> frozen = List.of(new VatBreakdownLine(new BigDecimal("20.00"), new BigDecimal("10.00"),
                new BigDecimal("2.00"), new BigDecimal("12.00")));
        final OrderEntity order = order(List.of(item("A", "12.00", 1, "20.00")), null);
        order.setVatBreakdown(frozen);
        assertThat(InvoiceSnapshotUtils.vatBreakdownOf(order)).isSameAs(frozen);

        final OrderEntity legacy = order(List.of(item("A", "100.00", 1, "20.00")), "20.00");
        legacy.setTotalAmount(new Money(new BigDecimal("110.00"), CurrencyCode.EUR));
        final List<VatBreakdownLine> recomputed = InvoiceSnapshotUtils.vatBreakdownOf(legacy);
        assertThat(recomputed).containsExactly(new VatBreakdownLine(new BigDecimal("20.00"), new BigDecimal("91.67"),
                new BigDecimal("18.33"), new BigDecimal("110.00")));
        assertThat(InvoiceSnapshotUtils.sumOf(recomputed, VatBreakdownLine::vatAmount)).isEqualByComparingTo("18.33");

        legacy.setVatBreakdown(List.of());
        assertThat(InvoiceSnapshotUtils.vatBreakdownOf(legacy)).hasSize(1);
    }

    @Test
    @DisplayName("seller: copy of the configured identity")
    void seller() {
        final InvoiceProperties.Seller seller = new InvoiceProperties.Seller();

        assertThat(InvoiceSnapshotUtils.sellerOf(seller)).isEqualTo(new InvoiceSeller("CyberTech SAS", "SAS au capital de 50 000 €",
                "12 rue de l'Innovation", "75011", "Paris", "France", "912 345 678", "RCS Paris 912 345 678",
                "FR74912345678", "facturation@cybertech.local"));
    }

    @Test
    @DisplayName("credit note lines: each returned line at its refunded amount, then the refunded shipping at the main rate")
    void creditNoteLines() {
        final OrderItemEntity laptop = item("Laptop", "1200.00", 2, "20.00");
        final OrderItemEntity book = item("Livre", "10.55", 1, "5.50");
        ReflectionTestUtils.setField(laptop, "id", 1L);
        ReflectionTestUtils.setField(book, "id", 2L);
        final OrderEntity order = order(List.of(laptop, book), "6.00");
        final ReturnRefund refund = new ReturnRefund(new BigDecimal("1206.55"), new BigDecimal("1200.55"), new BigDecimal("6.00"),
                true, null, List.of(new ReturnRefundLineAmount(1L, 1, new BigDecimal("1190.00")),
                new ReturnRefundLineAmount(2L, 1, new BigDecimal("10.55"))));

        assertThat(InvoiceSnapshotUtils.creditNoteLinesOf(order, refund)).containsExactly(
                new InvoiceLine("Laptop", 1, new BigDecimal("991.67"), new BigDecimal("1190.00"), new BigDecimal("20.00"),
                        new BigDecimal("991.67"), new BigDecimal("1190.00")),
                new InvoiceLine("Livre", 1, new BigDecimal("10.00"), new BigDecimal("10.55"), new BigDecimal("5.50"),
                        new BigDecimal("10.00"), new BigDecimal("10.55")),
                new InvoiceLine("Livraison DHL STANDARD", 1, new BigDecimal("5.00"), new BigDecimal("6.00"), new BigDecimal("20.00"),
                        new BigDecimal("5.00"), new BigDecimal("6.00")));
    }

    @Test
    @DisplayName("credit note of a partial return: no shipping line; unit price = refunded amount / quantity")
    void creditNoteLinesPartial() {
        final OrderItemEntity mouse = item("Souris", "20.00", 3, "20.00");
        ReflectionTestUtils.setField(mouse, "id", 5L);
        final ReturnRefund refund = new ReturnRefund(new BigDecimal("39.99"), new BigDecimal("39.99"), BigDecimal.ZERO,
                false, null, List.of(new ReturnRefundLineAmount(5L, 2, new BigDecimal("39.99"))));

        assertThat(InvoiceSnapshotUtils.creditNoteLinesOf(order(List.of(mouse), "6.00"), refund)).singleElement()
                .satisfies(line -> {
                    assertThat(line.quantity()).isEqualTo(2);
                    assertThat(line.unitPriceInclTax()).isEqualByComparingTo("20.00");
                    assertThat(line.totalInclTax()).isEqualByComparingTo("39.99");
                    assertThat(line.totalExclTax()).isEqualByComparingTo("33.33");
                });
    }
}
