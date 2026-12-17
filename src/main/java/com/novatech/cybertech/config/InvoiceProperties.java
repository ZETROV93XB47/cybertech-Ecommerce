package com.novatech.cybertech.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Invoices ({@code cybertech.invoice.*}, docs/invoices.md): who sells (printed on every invoice and
 * copied into it at issue time) and where the PDFs are stored.
 *
 * <p>The seller is fictitious (there is no real company behind the project). The PDFs go to their
 * own bucket, never to the product-image bucket, which is public-read.
 */
@Getter
@Setter
@Validated
@Component
@ConfigurationProperties(prefix = "cybertech.invoice")
public class InvoiceProperties {

    /** Private bucket of the invoice PDFs, created on first upload when missing. */
    @NotBlank
    private String bucket = "cybertech-invoices";

    /** Key prefix of the PDFs: {@code <prefix>/<year>/<number>.pdf}. */
    @NotBlank
    private String keyPrefix = "invoices";

    /** An invoice still without PDF after this delay is rendered again by INVOICE_PDF_JOB. */
    private Duration pdfRetryDelay = Duration.ofMinutes(2);

    @Valid
    private Seller seller = new Seller();

    /** Legal identity of the seller, as printed on the invoice. */
    @Getter
    @Setter
    public static class Seller {
        @NotBlank
        private String name = "CyberTech SAS";
        @NotBlank
        private String legalForm = "SAS au capital de 50 000 €";
        @NotBlank
        private String street = "12 rue de l'Innovation";
        @NotBlank
        private String zipCode = "75011";
        @NotBlank
        private String city = "Paris";
        @NotBlank
        private String country = "France";
        @NotBlank
        private String siren = "912 345 678";
        @NotBlank
        private String rcs = "RCS Paris 912 345 678";
        @NotBlank
        private String vatNumber = "FR74912345678";
        @NotBlank
        private String email = "facturation@cybertech.local";
    }
}
