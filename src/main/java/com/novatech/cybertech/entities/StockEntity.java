package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.enums.ReservationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.util.UUID;

@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(
        name = "stockTable",
        // Named like databaseSchemaInitFile.sql: unnamed, Hibernate added a second identical unique
        // index next to it. It also serves WHERE order_uuid = ? (left prefix), so no separate index.
        uniqueConstraints = @UniqueConstraint(name = "UQ_ORDER_PRODUCT", columnNames = {"order_uuid", "product_uuid"}),
        indexes = {
                @Index(name = "idx_stock_product_uuid", columnList = "product_uuid"),
                // Expired-reservation cleanup, every minute: WHERE reservationStatus = ? AND createdAt < ?
                @Index(name = "idx_stock_status_created", columnList = "reservationStatus, createdAt")
        }
)
@ToString(callSuper = true)
@EqualsAndHashCode(callSuper = true)
public class StockEntity extends BaseEntity<Long> {

    @Column(name = "order_uuid", nullable = false)
    private UUID orderUuid;

    @Column(name = "product_uuid", nullable = false)
    private UUID productUuid;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "reservationStatus", nullable = false)
    private ReservationStatus reservationStatus;
}
