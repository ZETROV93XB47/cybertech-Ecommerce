package com.novatech.cybertech.entities.valueObjects;

import java.io.Serializable;

/**
 * Seller identity as printed on an invoice, copied from {@code cybertech.invoice.seller.*} when
 * the invoice is issued: a later change of the configuration never rewrites an issued invoice.
 * Stored as JSON ({@code invoiceTable.seller}).
 */
public record InvoiceSeller(String name, String legalForm, String street, String zipCode, String city,
                            String country, String siren, String rcs, String vatNumber, String email)
        implements Serializable {
}
