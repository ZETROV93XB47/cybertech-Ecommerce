package com.novatech.cybertech.api.controllers.spec;

import com.novatech.cybertech.api.error.model.ErrorResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditSummaryResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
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


import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@Tag(name = "Store credit", description = "Store credit of the connected user, earned by returns refunded as store credit")
public interface StoreCreditControllerApiSpec {

    @Operation(summary = "My store credit",
            description = "Balance (VAT included) of the store credit earned by the returns the user chose to have refunded "
                    + "as store credit (refundMethod STORE_CREDIT in POST /returns), credited when the return is accepted and "
                    + "valid 12 months; the amount expiring first and when. A user who never got store credit gets zeros. "
                    + "Spending it on an order is not available yet.",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Store credit summary",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = StoreCreditSummaryResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - USER or ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<StoreCreditSummaryResponseDto> getMySummary(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt);

    @Operation(summary = "My store credit history (paginated)",
            description = "Movements of the connected user's store credit, as a PagedModel ({content, page}): CREDIT (a return "
                    + "refunded as store credit, with its remaining amount and expiry) and EXPIRE. "
                    + "Defaults: page=0, size=20, sort=occurredAt,desc.",
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "page", description = "0-based page index (default 0)", required = false),
                    @Parameter(name = "size", description = "Page size (default 20, max 100)", required = false),
                    @Parameter(name = "sort", description = "property,direction (default occurredAt,desc)", required = false)
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "One page of movements (possibly empty)"),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - USER or ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<Page<StoreCreditTransactionResponseDto>> getMyHistory(
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
            @Parameter(hidden = true) Pageable pageable);
}
