package com.novatech.cybertech.utils;

import com.novatech.cybertech.dto.data.InvoicePdf;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** HTTP response of a stored PDF (invoice, credit note): {@code application/pdf}, downloaded as an attachment. */
public final class PdfResponseUtils {

    private PdfResponseUtils() {
    }

    public static ResponseEntity<byte[]> attachment(final InvoicePdf pdf) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(pdf.fileName()).build().toString())
                .body(pdf.content());
    }
}
