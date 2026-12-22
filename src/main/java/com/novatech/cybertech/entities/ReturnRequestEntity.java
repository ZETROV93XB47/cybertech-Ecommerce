package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.enums.RefundMethod;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.annotations.Type;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A customer's request to send back some (or all) units of a delivered order. Each line is a
 * {@link ReturnItemEntity}. The order itself is not changed by the return before the refund.
 * Optimistic locking ({@code version}, {@link BaseEntity}) guards the admin decisions; the
 * request and the settlement are serialised per order by a row lock on the order (see
 * {@code ReturnRequestServiceImp#requestReturn} and {@code ReturnSettlementTransactionalDelegateImp}).
 * Once {@code ACCEPTED} it carries what is refunded ({@link #refundAmount}, frozen VAT breakdown)
 * and the state of the Stripe refund request ({@link #refundRequestedAt}, attempts, last error).
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "returnRequestTable",
        uniqueConstraints = @UniqueConstraint(name = "uk_return_request_tracking_number", columnNames = "returnTrackingNumber"),
        indexes = {
                @Index(name = "idx_return_request_status_approved", columnList = "status, approvedAt"),
                @Index(name = "idx_return_request_user_requested", columnList = "userId, requestedAt"),
                @Index(name = "idx_return_request_status_received", columnList = "status, receivedAt"),
                @Index(name = "idx_return_request_status_accepted", columnList = "status, acceptedAt")
        })
@ToString(callSuper = true, exclude = {"order", "user", "items"})
@EqualsAndHashCode(callSuper = true, exclude = {"order", "user", "items"})
public class ReturnRequestEntity extends BaseEntity<Long> {

    /** Removed with its order (delivered orders can be deleted by an admin). */
    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "orderId", nullable = false, foreignKey = @ForeignKey(name = "fk_return_request_order"))
    private OrderEntity order;

    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "userId", nullable = false, foreignKey = @ForeignKey(name = "fk_return_request_user"))
    private UserEntity user;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ReturnStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = 30)
    private ReturnReason reason;

    /** Optional free text of the customer. */
    @Column(name = "comment", length = 1000)
    private String comment;

    /** Simulated return label of {@link #carrier}, set on approval. */
    @Column(name = "returnTrackingNumber", length = 40)
    private String returnTrackingNumber;

    /** Carrier of the return: the one that delivered the order. */
    @Enumerated(EnumType.STRING)
    @Column(name = "carrier", nullable = false, length = 20)
    private ShippingProvider carrier;

    @Column(name = "requestedAt", nullable = false)
    private LocalDateTime requestedAt;

    /** Start of the simulated transit ({@code cybertech.returns.transit-delay}). */
    @Column(name = "approvedAt")
    private LocalDateTime approvedAt;

    @Column(name = "rejectedAt")
    private LocalDateTime rejectedAt;

    @Column(name = "rejectionReason", length = 500)
    private String rejectionReason;

    @Column(name = "receivedAt")
    private LocalDateTime receivedAt;

    /** End of the inspection, whatever its outcome. */
    @Column(name = "inspectedAt")
    private LocalDateTime inspectedAt;

    /** Inspection passed: the refund is computed and requested. */
    @Column(name = "acceptedAt")
    private LocalDateTime acceptedAt;

    /** {@code REFUSED_AFTER_INSPECTION}: why, shown to the customer. */
    @Column(name = "refusalReason", length = 500)
    private String refusalReason;

    /**
     * This return completed the return of every unit of the order: shipping is refunded with it
     * and the order becomes {@code RETURNED} once the refund is confirmed.
     */
    @Builder.Default
    @Column(name = "totalReturn", nullable = false)
    private boolean totalReturn = false;

    /** Amount refunded, VAT and {@link #refundShippingAmount} included (see {@code ReturnRefundCalculationUtils}). */
    @Column(name = "refundAmount", precision = 19, scale = 2)
    private BigDecimal refundAmount;

    /** Part of {@link #refundAmount} that refunds the order's shipping (total return only, 0 otherwise). */
    @Column(name = "refundShippingAmount", precision = 19, scale = 2)
    private BigDecimal refundShippingAmount;

    /**
     * Part of {@link #refundAmount} given back to the store credit the order was paid with (lot C2b,
     * docs/store-credit.md), to the lots it came from, at the acceptance. The rest goes to the card
     * (or, for a {@code STORE_CREDIT} return, to a new store credit lot). Null = 0.
     */
    @Column(name = "storeCreditRestoredAmount", precision = 19, scale = 2)
    private BigDecimal storeCreditRestoredAmount;

    /** VAT of {@link #refundAmount} per rate, from the lines' frozen rates (future credit note). Like {@code OrderEntity#vatBreakdown}. */
    @Type(JsonType.class)
    @Column(name = "vatBreakdown", columnDefinition = "json")
    private List<VatBreakdownLine> vatBreakdown;

    /** When Stripe accepted the refund request; null while it still has to be (re)requested. */
    @Column(name = "refundRequestedAt")
    private LocalDateTime refundRequestedAt;

    /** Failed refund requests so far ({@code RetryReturnRefundsTasklet} gives up after a maximum). */
    @Builder.Default
    @Column(name = "refundAttempts", nullable = false)
    private int refundAttempts = 0;

    @Column(name = "refundLastError", length = 1000)
    private String refundLastError;

    /**
     * Refunds of this return Stripe accepted and then reported failed ({@code refund.failed}): the
     * next request uses keys of this series ({@code ReturnRefundUtils#idempotencyKey}), 0 before.
     */
    @Builder.Default
    @Column(name = "refundGeneration", nullable = false)
    private int refundGeneration = 0;

    /**
     * Set when an admin settled the refund outside Stripe after the retries gave up (returns 3/3,
     * {@code POST /admin/returns/{uuid}/refunded-manually}): how it was refunded.
     */
    @Column(name = "manualRefundNote", length = 500)
    private String manualRefundNote;

    /** Refund confirmed by Stripe ({@code charge.refunded}). */
    @Column(name = "refundedAt")
    private LocalDateTime refundedAt;

    /** Credit note issued at the acceptance (docs/invoices.md); denormalized, no inverse relation. */
    @JdbcTypeCode(SqlTypes.UUID)
    @Column(name = "creditNoteUuid")
    private UUID creditNoteUuid;

    @Column(name = "creditNoteNumber", length = 32)
    private String creditNoteNumber;

    /**
     * How the refund is paid, chosen with the request. Null only on returns requested before
     * store credit existed, read as {@link RefundMethod#CARD} ({@code ReturnRefundUtils#isStoreCredit}).
     */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "refundMethod", length = 20)
    private RefundMethod refundMethod = RefundMethod.CARD;

    @Builder.Default
    @OneToMany(mappedBy = "returnRequest", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<ReturnItemEntity> items = new ArrayList<>();
}
