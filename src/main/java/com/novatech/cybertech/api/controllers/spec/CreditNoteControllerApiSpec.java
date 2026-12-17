package com.novatech.cybertech.api.controllers.spec;

import com.novatech.cybertech.api.error.model.ErrorResponseDto;
import com.novatech.cybertech.dto.response.creditnote.CreditNoteResponseDto;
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

@Tag(name = "Credit notes", description = "Credit notes of the connected user's returns, issued when a return is accepted")
public interface CreditNoteControllerApiSpec {

    @Operation(summary = "My credit notes (paginated)",
            description = "One page of the caller's credit notes as a PagedModel ({content, page}): number, issue date, "
                    + "corrected invoice, return, order, refunded totals excluding / including VAT, VAT per rate, and whether "
                    + "the PDF is ready. A credit note is issued when a return is accepted. Defaults: page=0, size=20, sort=issuedAt,desc.",
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "page", description = "0-based page index (default 0)", required = false),
                    @Parameter(name = "size", description = "Page size (default 20, max 100)", required = false),
                    @Parameter(name = "sort", description = "property,direction (default issuedAt,desc)", required = false)
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "One page of credit notes (possibly empty)"),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<Page<CreditNoteResponseDto>> getMine(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                     @Parameter(hidden = true) Pageable pageable);

    @Operation(summary = "Download the PDF of a credit note",
            description = "The PDF stored when the credit note was issued, never re-rendered (attachment, file name <number>.pdf). "
                    + "Own credit notes only; an admin can download any. The PDF is rendered right after the return is accepted: "
                    + "until then (or if rendering failed, retried every 5 minutes) the answer is 409.",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "The PDF",
                            content = @Content(mediaType = APPLICATION_PDF_VALUE)),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "CREDIT_NOTE_NOT_FOUND - unknown, or another user's",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = "INVOICE_PDF_NOT_READY - PDF not rendered yet",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<byte[]> getPdf(@Parameter(description = "UUID of the credit note") UUID uuid,
                                  @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt);
}
