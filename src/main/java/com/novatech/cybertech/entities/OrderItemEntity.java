package com.novatech.cybertech.entities;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "orderItemTable")
@ToString(callSuper = true, exclude = {"orderEntity", "productEntity"})
@EqualsAndHashCode(callSuper = true, exclude = {"orderEntity", "productEntity"})
public class OrderItemEntity extends BaseEntity<Long> {

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "unitPrice", precision = 10, scale = 2, nullable = false)
    private BigDecimal unitPrice;

    @Column(name = "subtotal", precision = 10, scale = 2, nullable = false)
    private BigDecimal subtotal;

    /**
     * VAT rate (percent) the line was sold at — its product category's rate when the line got its
     * {@link #unitPrice}, frozen so a later rate change never rewrites the order. Null only on rows
     * written before VAT existed and not backfilled (see {@code sql/migrations/2026-11-28-vat.sql}).
     */
    @Column(name = "vatRate", precision = 5, scale = 2)
    private BigDecimal vatRate;

    /**
     * Product name when the line got its {@link #unitPrice}: the designation printed on the invoice,
     * frozen so a later rename in the catalogue never rewrites it. Null on rows written before it
     * existed: the invoice then falls back to the product's current name.
     */
    @Column(name = "productName")
    private String productName;

    @ManyToOne(fetch = FetchType.LAZY, cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    @JoinColumn(name = "orderId", nullable = false)
    private OrderEntity orderEntity;

    @ManyToOne(fetch = FetchType.LAZY, cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    @JoinColumn(name = "productEntity", nullable = false)
    private ProductEntity productEntity;
}
