package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.enums.DocumentSeries;
import com.novatech.cybertech.entities.valueObjects.InvoiceBuyer;
import com.novatech.cybertech.entities.valueObjects.InvoiceLine;
import com.novatech.cybertech.entities.valueObjects.InvoiceSeller;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.Type;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * What an invoice and a credit note share (docs/invoices.md): number, frozen content copied at
 * issue time and never recomputed (seller, buyer, lines, totals, VAT per rate), stored PDF.
 */
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@MappedSuperclass
@ToString(callSuper = true)
@EqualsAndHashCode(callSuper = true)
public abstract class BillingDocumentEntity extends BaseEntity<Long> {

    /**
     * {@code FA-2026-000042} / {@code AV-2026-000007}: prefix, year of issue, database id
     * ({@code DocumentNumberUtils}). A provisional unique value between the insert and the number
     * update of the issuing transaction.
     */
    @Column(name = "number", nullable = false, unique = true, length = 32)
    private String number;

    @Column(name = "issuedAt", nullable = false)
    private LocalDateTime issuedAt;

    /** Uuid of the order, printed as its reference. */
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

    /** Invoice: products (before discount) then shipping. Credit note: returned units (after discount) then shipping. */
    @Type(JsonType.class)
    @Column(name = "invoiceLines", columnDefinition = "json", nullable = false)
    private List<InvoiceLine> lines;

    /** Campaign or loyalty reward of the order (invoice only); null without discount. */
    @Column(name = "discountLabel")
    private String discountLabel;

    /** Discount granted, VAT included (0 without discount, always 0 on a credit note). */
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

    /** VAT per rate, highest rate first: the order's (invoice) or the return's (credit note) frozen breakdown. */
    @Type(JsonType.class)
    @Column(name = "vatBreakdown", columnDefinition = "json", nullable = false)
    private List<VatBreakdownLine> vatBreakdown;

    /** Object key of the PDF in {@code cybertech.invoice.bucket}; null until it is stored. */
    @Column(name = "pdfKey")
    private String pdfKey;

    /** SHA-256 (hex) of the stored PDF: proves it was not altered since. */
    @Column(name = "pdfSha256", length = 64)
    private String pdfSha256;

    @Column(name = "pdfGeneratedAt")
    private LocalDateTime pdfGeneratedAt;

    /** Series of the document: number prefix, PDF template. */
    public abstract DocumentSeries series();
}
