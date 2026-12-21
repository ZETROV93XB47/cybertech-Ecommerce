package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.enums.DocumentSeries;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Invoice of an order, issued when the order ships (docs/invoices.md). Everything printed on it
 * is copied here at issue time and never recomputed: seller, buyer, lines with their designation,
 * discount, totals and VAT per rate (from the order's frozen columns). Only the PDF columns are
 * written afterwards, once the PDF has been rendered and stored.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "invoiceTable", indexes = {
        @Index(name = "idx_invoice_issued_at", columnList = "issuedAt"),
        @Index(name = "idx_invoice_pdf_missing", columnList = "pdfKey, issuedAt")
})
@ToString(callSuper = true, exclude = "order")
@EqualsAndHashCode(callSuper = true, exclude = "order")
public class InvoiceEntity extends BillingDocumentEntity {

    /** One invoice per order. Removed with its order (an admin can delete a delivered order). */
    @OneToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "orderId", nullable = false, unique = true, foreignKey = @ForeignKey(name = "fk_invoice_order"))
    private OrderEntity order;

    /**
     * Part of {@code totalInclTax} paid with store credit, copied from the order; null without. A
     * means of payment: the totals and the VAT are the full ones (multi-purpose voucher).
     */
    @Column(name = "paidByStoreCredit", precision = 19, scale = 2)
    private BigDecimal paidByStoreCredit;

    /** When the order was paid (by card); null if the order carries no payment date. */
    @Column(name = "paidAt")
    private LocalDateTime paidAt;

    /** Issued after the shipping: order shipped before invoices existed, invoiced when a return is accepted. */
    @Column(name = "lateIssue", nullable = false)
    private boolean lateIssue;

    @Override
    public DocumentSeries series() {
        return DocumentSeries.INVOICE;
    }
}
