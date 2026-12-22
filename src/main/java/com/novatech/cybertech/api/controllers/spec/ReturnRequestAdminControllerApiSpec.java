package com.novatech.cybertech.api.controllers.spec;

import com.novatech.cybertech.api.error.model.ErrorResponseDto;
import com.novatech.cybertech.dto.request.returns.ReturnInspectionRequestDto;
import com.novatech.cybertech.dto.request.returns.ReturnManualRefundRequestDto;
import com.novatech.cybertech.dto.response.returns.ReturnRefundFailureResponseDto;
import com.novatech.cybertech.dto.request.returns.ReturnRejectionRequestDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.enums.ReturnStatus;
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

import java.util.Set;
import java.util.UUID;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@Tag(name = "Returns (admin)", description = "Back-office of the product returns (ADMIN role)")
public interface ReturnRequestAdminControllerApiSpec {

    @Operation(summary = "All returns (paginated), optional status filter",
            description = "Repeat status to filter on several (status=REQUESTED&status=APPROVED). "
                    + "Defaults: page=0, size=20, sort=requestedAt,desc.",
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "page", description = "0-based page index (default 0)", required = false),
                    @Parameter(name = "size", description = "Page size (default 20, max 100)", required = false),
                    @Parameter(name = "sort", description = "property,direction (default requestedAt,desc)", required = false)
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "One page of returns (possibly empty)"),
                    @ApiResponse(responseCode = "400", description = "METHOD_ARGUMENT_TYPE_MISMATCH - unknown status",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<Page<ReturnRequestResponseDto>> getAll(@Parameter(description = "Statuses to keep (all when absent)") Set<ReturnStatus> status,
                                                           @Parameter(hidden = true) Pageable pageable);

    @Operation(summary = "Approve a requested return",
            description = "REQUESTED -> APPROVED: issues the return tracking number of the order's carrier. "
                    + "The parcel is RECEIVED about 1 hour later (simulated transit).",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Approved return",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReturnRequestResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "RETURN_REQUEST_NOT_FOUND",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = "INVALID_RETURN_STATUS_TRANSITION - not REQUESTED; "
                            + "CONCURRENT_MODIFICATION - decided at the same time by someone else",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<ReturnRequestResponseDto> approve(@Parameter(description = "UUID of the return") UUID uuid);

    @Operation(summary = "Reject a requested return",
            description = "REQUESTED -> REJECTED with a reason shown to the customer. Its units can be returned again.",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Rejected return",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReturnRequestResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST - blank reason or more than 500 characters",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "RETURN_REQUEST_NOT_FOUND",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = "INVALID_RETURN_STATUS_TRANSITION - not REQUESTED; "
                            + "CONCURRENT_MODIFICATION - decided at the same time by someone else",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<ReturnRequestResponseDto> reject(@Parameter(description = "UUID of the return") UUID uuid,
                                                    ReturnRejectionRequestDto request);

    @Operation(summary = "Inspect a received return",
            description = "RECEIVED -> ACCEPTED or REFUSED_AFTER_INSPECTION. ACCEPT settles the return: refund computed "
                    + "(paid unit prices minus their share of the order's discount; shipping too and exactly what is left "
                    + "to refund when every unit of the order is returned), units put back in stock for WITHDRAWAL / "
                    + "WRONG_ITEM (items[].restocked), loyalty points earned on them taken back. The Stripe refund is "
                    + "requested right after; the return becomes REFUNDED when Stripe confirms it. REFUSE needs a "
                    + "refusalReason: nothing is refunded nor restocked.",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Inspected return",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReturnRequestResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST - missing decision, REFUSE without "
                            + "refusalReason, or refusalReason longer than 500 characters",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "RETURN_REQUEST_NOT_FOUND",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = "INVALID_RETURN_STATUS_TRANSITION - not RECEIVED; "
                            + "CONCURRENT_MODIFICATION - inspected at the same time by someone else (or the simulation)",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<ReturnRequestResponseDto> inspect(@Parameter(description = "UUID of the return") UUID uuid,
                                                     ReturnInspectionRequestDto request);

    @Operation(summary = "Failed refunds of accepted returns (paginated)",
            description = "ACCEPTED card returns whose Stripe refund failed at least once and is still not accepted. "
                    + "abandoned = the retry job gave up (refundAttempts >= maxAttempts): retry it or settle it by hand. "
                    + "Defaults: page=0, size=20, sort=acceptedAt,asc.",
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "page", description = "0-based page index (default 0)", required = false),
                    @Parameter(name = "size", description = "Page size (default 20, max 100)", required = false),
                    @Parameter(name = "sort", description = "property,direction (default acceptedAt,asc)", required = false)
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "One page of failed refunds (possibly empty)"),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<Page<ReturnRefundFailureResponseDto>> getRefundFailures(@Parameter(hidden = true) Pageable pageable);

    @Operation(summary = "Retry the refund of an accepted return now",
            description = "Resets refundAttempts to 0 and requests the Stripe refund again, under the same idempotency keys "
                    + "(Stripe never refunds twice). Stripe accepts it: refundRequestedAt set, REFUNDED on charge.refunded. "
                    + "It fails again: the failure is recorded and the retry job takes it again.",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "The return after the request",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReturnRequestResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "RETURN_REQUEST_NOT_FOUND",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = "INVALID_RETURN_STATUS_TRANSITION - not an ACCEPTED card return, "
                            + "or Stripe already accepted its refund",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<ReturnRequestResponseDto> retryRefund(@Parameter(description = "UUID of the return") UUID uuid);

    @Operation(summary = "Settle the refund of an accepted return by hand",
            description = "For a refund Stripe never accepted, paid outside of it (bank transfer, Stripe dashboard): the note says how. "
                    + "The return becomes REFUNDED (refundedManually = true), the order RETURNED on a total return, and the "
                    + "customer gets the refund e-mail. Nothing is sent to Stripe.",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Refunded return",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReturnRequestResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST - blank note or more than 500 characters",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - ADMIN role required",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "RETURN_REQUEST_NOT_FOUND",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = "INVALID_RETURN_STATUS_TRANSITION - not an ACCEPTED card return, "
                            + "or Stripe already accepted its refund (wait for its confirmation)",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<ReturnRequestResponseDto> markRefundedManually(@Parameter(description = "UUID of the return") UUID uuid,
                                                                  ReturnManualRefundRequestDto request);
}
