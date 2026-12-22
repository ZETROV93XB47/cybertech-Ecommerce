package com.novatech.cybertech.entities;

import com.novatech.cybertech.entities.enums.DocumentSeries;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

/**
 * Credit note of an accepted return (docs/invoices.md): the returned units (after their share of
 * the discount), the shipping of a total return, the return's frozen VAT, and the number of the
 * invoice it corrects. Issued in the transaction that accepts the return.
 */
@Entity
@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "creditNoteTable", indexes = {
        @Index(name = "idx_credit_note_issued_at", columnList = "issuedAt"),
        @Index(name = "idx_credit_note_pdf_missing", columnList = "pdfKey, issuedAt")
})
@ToString(callSuper = true, exclude = {"invoice", "returnRequest"})
@EqualsAndHashCode(callSuper = true, exclude = {"invoice", "returnRequest"})
public class CreditNoteEntity extends BillingDocumentEntity {

    /** Invoice this credit note corrects. Removed with it (and so with the order). */
    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "invoiceId", nullable = false, foreignKey = @ForeignKey(name = "fk_credit_note_invoice"))
    private InvoiceEntity invoice;

    /** Number of the corrected invoice, printed on the credit note. */
    @Column(name = "invoiceNumber", nullable = false, length = 32)
    private String invoiceNumber;

    /** One credit note per accepted return. */
    @OneToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "returnRequestId", nullable = false, unique = true, foreignKey = @ForeignKey(name = "fk_credit_note_return_request"))
    private ReturnRequestEntity returnRequest;

    @JdbcTypeCode(SqlTypes.UUID)
    @Column(name = "returnUuid", nullable = false)
    private UUID returnUuid;

    @Override
    public DocumentSeries series() {
        return DocumentSeries.CREDIT_NOTE;
    }
}
