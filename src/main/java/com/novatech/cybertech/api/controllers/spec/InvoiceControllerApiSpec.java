package com.novatech.cybertech.api.controllers.spec;

import com.novatech.cybertech.api.error.model.ErrorResponseDto;
import com.novatech.cybertech.dto.response.invoice.InvoiceResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;
import static org.springframework.http.MediaType.APPLICATION_PDF_VALUE;

@Tag(name = "Invoices", description = "Invoices of the connected user's orders, issued when an order ships")
public interface InvoiceControllerApiSpec {

    @Operation(summary = "My invoices (paginated)",
            description = "One page of the caller's invoices as a PagedModel ({content, page}): number, issue date, order, "
                    + "totals excluding / including VAT, VAT per rate, and whether the PDF is ready. An invoice is issued when "
                    + "its order ships. Defaults: page=0, size=20, sort=issuedAt,desc.",
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "page", description = "0-based page index (default 0)", required = false),
                    @Parameter(name = "size", description = "Page size (default 20, max 100)", required = false),
                    @Parameter(name = "sort", description = "property,direction (default issuedAt,desc)", required = false)
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "One page of invoices (possibly empty)"),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<Page<InvoiceResponseDto>> getMine(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                     @Parameter(hidden = true) Pageable pageable);

    @Operation(summary = "Download the PDF of an invoice",
            description = "The PDF stored when the invoice was issued, never re-rendered (attachment, file name <number>.pdf). "
                    + "Own invoices only; an admin can download any invoice. The PDF is rendered right after the shipping: "
                    + "until then (or if rendering failed, retried every 5 minutes) the answer is 409.",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "The PDF",
                            content = @Content(mediaType = APPLICATION_PDF_VALUE)),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "INVOICE_NOT_FOUND - unknown, or another user's",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = "INVOICE_PDF_NOT_READY - PDF not rendered yet",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<byte[]> getPdf(@Parameter(description = "UUID of the invoice") UUID uuid,
                                  @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt);
}
