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

import java.time.LocalDate;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@Tag(name = "Invoices (admin)", description = "Every issued invoice (ADMIN role)")
public interface InvoiceAdminControllerApiSpec {

    @Operation(summary = "All invoices (paginated), optional issue-date range",
            description = "Invoices issued from `from` to `to` included (ISO dates, each optional). The PDF of any invoice is "
                    + "downloaded with GET /invoices/{uuid}/pdf. Defaults: page=0, size=20, sort=issuedAt,desc.",
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "page", description = "0-based page index (default 0)", required = false),
                    @Parameter(name = "size", description = "Page size (default 20, max 100)", required = false),
                    @Parameter(name = "sort", description = "property,direction (default issuedAt,desc)", required = false)
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "One page of invoices (possibly empty)"),
                    @ApiResponse(responseCode = "400", description = "METHOD_ARGUMENT_TYPE_MISMATCH - date not in yyyy-MM-dd",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<Page<InvoiceResponseDto>> getAll(@Parameter(description = "First issue date included (yyyy-MM-dd)") LocalDate from,
                                                    @Parameter(description = "Last issue date included (yyyy-MM-dd)") LocalDate to,
                                                    @Parameter(hidden = true) Pageable pageable);
}
