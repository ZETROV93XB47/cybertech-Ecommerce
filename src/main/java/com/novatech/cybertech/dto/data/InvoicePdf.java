package com.novatech.cybertech.dto.data;

/**
 * A stored invoice PDF ready to be downloaded.
 *
 * @param fileName download name, {@code <number>.pdf}
 * @param content  the PDF bytes, exactly as stored when the invoice was issued
 */
public record InvoicePdf(String fileName, byte[] content) {
}
