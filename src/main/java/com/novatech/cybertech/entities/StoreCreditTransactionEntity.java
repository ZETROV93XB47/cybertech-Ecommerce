package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.enums.StoreCreditTransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One movement of a customer's store credit; the balance is the sum of the movements (no account
 * row, docs/store-credit.md).
 *
 * <p>A {@link StoreCreditTransactionType#CREDIT} row is also a lot: {@link #remainingAmount} is
 * what is still unspent, {@link #expiresAt} when it expires (the expiry job then writes an
 * {@link StoreCreditTransactionType#EXPIRE} row and sets the rest to 0). One CREDIT per return
 * ({@code uk_store_credit_return_request}): crediting a return twice is impossible.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "storeCreditTable",
        uniqueConstraints = @UniqueConstraint(name = "uk_store_credit_return_request", columnNames = "returnRequestId"),
        indexes = {
                @Index(name = "idx_store_credit_user_occurred", columnList = "userId, occurredAt"),
                @Index(name = "idx_store_credit_lot_expiry", columnList = "type, remainingAmount, expiresAt"),
                @Index(name = "idx_store_credit_order", columnList = "orderId")
        })
@ToString(callSuper = true, exclude = {"user", "returnRequest", "order"})
@EqualsAndHashCode(callSuper = true, exclude = {"user", "returnRequest", "order"})
public class StoreCreditTransactionEntity extends BaseEntity<Long> {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "userId", nullable = false, foreignKey = @ForeignKey(name = "fk_store_credit_user"))
    private UserEntity user;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private StoreCreditTransactionType type;

    /** Signed, VAT included: positive for CREDIT / RESTORE, negative for EXPIRE / USE. */
    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    /** CREDIT lots only: amount of this lot not yet spent or expired. Null on other types. */
    @Column(name = "remainingAmount", precision = 19, scale = 2)
    private BigDecimal remainingAmount;

    /** CREDIT lots only: when the unspent amount of this lot expires. */
    @Column(name = "expiresAt")
    private LocalDateTime expiresAt;

    @Column(name = "occurredAt", nullable = false)
    private LocalDateTime occurredAt;

    /** CREDIT: the return refunded as store credit; stays in the history (null) if the return is deleted. */
    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    @JoinColumn(name = "returnRequestId", foreignKey = @ForeignKey(name = "fk_store_credit_return_request"))
    private ReturnRequestEntity returnRequest;

    /** USE / RESTORE: the order the credit was spent on; stays in the history (null) if the order is deleted. */
    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    @JoinColumn(name = "orderId", foreignKey = @ForeignKey(name = "fk_store_credit_order"))
    private OrderEntity order;

    /** EXPIRE / USE / RESTORE: the CREDIT lot the amount came from or went back to. */
    @Column(name = "lotId")
    private Long lotId;

    @Column(name = "description", length = 255)
    private String description;
}
