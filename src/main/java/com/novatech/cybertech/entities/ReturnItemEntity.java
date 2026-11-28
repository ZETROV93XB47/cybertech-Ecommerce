package com.novatech.cybertech.entities;

import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** Units of one order line sent back in a {@link ReturnRequestEntity}. */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "returnItemTable")
@ToString(callSuper = true, exclude = {"returnRequest", "orderItem"})
@EqualsAndHashCode(callSuper = true, exclude = {"returnRequest", "orderItem"})
public class ReturnItemEntity extends BaseEntity<Long> {

    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "returnRequestId", nullable = false, foreignKey = @ForeignKey(name = "fk_return_item_request"))
    private ReturnRequestEntity returnRequest;

    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "orderItemId", nullable = false, foreignKey = @ForeignKey(name = "fk_return_item_order_item"))
    private OrderItemEntity orderItem;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;
}
