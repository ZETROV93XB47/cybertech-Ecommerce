package com.novatech.cybertech.entities.valueObjects;

import java.io.Serializable;

/**
 * Customer as printed on an invoice: name of the account and delivery address of the order (the
 * model has no separate billing address). Stored as JSON ({@code invoiceTable.buyer}).
 */
public record InvoiceBuyer(String name, String street, String zipCode, String city, String country)
        implements Serializable {
}
