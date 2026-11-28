package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A customer's request to send back some (or all) units of a delivered order. Each line is a
 * {@link ReturnItemEntity}. The order itself is not changed by the return before the refund.
 * Optimistic locking ({@code version}, {@link BaseEntity}) guards the admin decisions; the
 * request itself is serialised per order by a row lock on the order (see
 * {@code ReturnRequestServiceImp#requestReturn}).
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
                @Index(name = "idx_return_request_user_requested", columnList = "userId, requestedAt")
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

    @Builder.Default
    @OneToMany(mappedBy = "returnRequest", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<ReturnItemEntity> items = new ArrayList<>();
}
