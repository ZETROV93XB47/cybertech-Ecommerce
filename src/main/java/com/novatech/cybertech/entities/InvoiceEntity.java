package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.valueObjects.InvoiceBuyer;
import com.novatech.cybertech.entities.valueObjects.InvoiceLine;
import com.novatech.cybertech.entities.valueObjects.InvoiceSeller;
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
import java.util.List;
import java.util.UUID;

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
public class InvoiceEntity extends BaseEntity<Long> {

    /** Gapless number, {@code FA-2026-000001} ({@code DocumentNumberService}). */
    @Column(name = "number", nullable = false, unique = true, length = 32)
    private String number;

    @Column(name = "issuedAt", nullable = false)
    private LocalDateTime issuedAt;

    /** One invoice per order. Removed with its order (an admin can delete a delivered order). */
    @OneToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "orderId", nullable = false, unique = true, foreignKey = @ForeignKey(name = "fk_invoice_order"))
    private OrderEntity order;

    /** Uuid of the order, printed as its reference (kept if the order row is ever reloaded lazily). */
    @JdbcTypeCode(SqlTypes.UUID)
    @Column(name = "orderUuid", nullable = false)
    private UUID orderUuid;

    @Column(name = "orderDate", nullable = false)
    private LocalDateTime orderDate;

    @Type(JsonType.class)
    @Column(name = "seller", columnDefinition = "json", nullable = false)
    private InvoiceSeller seller;

    @Type(JsonType.class)
    @Column(name = "buyer", columnDefinition = "json", nullable = false)
    private InvoiceBuyer buyer;

    /** Products, then the shipping when charged; before the discount. */
    @Type(JsonType.class)
    @Column(name = "invoiceLines", columnDefinition = "json", nullable = false)
    private List<InvoiceLine> lines;

    /** Campaign or loyalty reward applied to the order; null without discount. */
    @Column(name = "discountLabel")
    private String discountLabel;

    /** Discount granted, VAT included (0 without discount). */
    @Column(name = "discountAmount", precision = 19, scale = 2, nullable = false)
    private BigDecimal discountAmount;

    @Column(name = "totalExclTax", precision = 19, scale = 2, nullable = false)
    private BigDecimal totalExclTax;

    @Column(name = "totalVat", precision = 19, scale = 2, nullable = false)
    private BigDecimal totalVat;

    @Column(name = "totalInclTax", precision = 19, scale = 2, nullable = false)
    private BigDecimal totalInclTax;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    /** VAT per rate after discount, highest rate first: the order's frozen breakdown. */
    @Type(JsonType.class)
    @Column(name = "vatBreakdown", columnDefinition = "json", nullable = false)
    private List<VatBreakdownLine> vatBreakdown;

    /** When the order was paid (by card); null if the order carries no payment date. */
    @Column(name = "paidAt")
    private LocalDateTime paidAt;

    /** Issued after the shipping, for an order shipped before invoices existed (docs/invoices.md). */
    @Column(name = "lateIssue", nullable = false)
    private boolean lateIssue;

    /** Object key of the PDF in {@code cybertech.invoice.bucket}; null until it is stored. */
    @Column(name = "pdfKey")
    private String pdfKey;

    /** SHA-256 (hex) of the stored PDF: proves it was not altered since. */
    @Column(name = "pdfSha256", length = 64)
    private String pdfSha256;

    @Column(name = "pdfGeneratedAt")
    private LocalDateTime pdfGeneratedAt;
}
