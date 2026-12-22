package com.novatech.cybertech.api.controllers.spec;

import com.novatech.cybertech.api.error.model.ErrorResponseDto;
import com.novatech.cybertech.dto.request.returns.ReturnRequestCreateDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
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

@Tag(name = "Returns", description = "Product returns of the connected user's delivered orders")
public interface ReturnRequestControllerApiSpec {

    @Operation(summary = "Return products of a delivered order",
            description = "Sends back some units of a DELIVERED order of the caller, within 14 days of delivery "
                    + "(cybertech.returns.window). items[].orderItemUuid is orderItems[].orderItemUuid of the order; "
                    + "the same line twice is summed. Per line, at most the ordered quantity minus the units already in "
                    + "the order's other returns (rejected ones excepted). WITHDRAWAL is APPROVED at once with a return "
                    + "tracking number (carrier = the order's); other reasons stay REQUESTED until an admin decides. "
                    + "An approved return becomes RECEIVED about 1 hour later (simulated transit).",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "201", description = "Return created (REQUESTED, or APPROVED for WITHDRAWAL)",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReturnRequestResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST - missing order / items / reason, quantity <= 0, comment > 1000 chars; "
                            + "RETURN_ITEM_NOT_IN_ORDER - a line is not part of the order",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "ORDER_DOESNT_BELONGS_TO_USER - order of another user",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "ORDER_NOT_FOUND",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = "ORDER_NOT_RETURNABLE - order not delivered; RETURN_WINDOW_EXPIRED - "
                            + "more than 14 days since delivery; RETURN_QUANTITY_EXCEEDED - more units than left to return",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<ReturnRequestResponseDto> requestReturn(ReturnRequestCreateDto request,
                                                           @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt);

    @Operation(summary = "My returns (paginated)",
            description = "One page of the caller's returns, every status, as a PagedModel ({content, page}). "
                    + "Defaults: page=0, size=20, sort=requestedAt,desc.",
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "page", description = "0-based page index (default 0)", required = false),
                    @Parameter(name = "size", description = "Page size (default 20, max 100)", required = false),
                    @Parameter(name = "sort", description = "property,direction (default requestedAt,desc)", required = false)
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "One page of returns (possibly empty)"),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<Page<ReturnRequestResponseDto>> getMine(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                            @Parameter(hidden = true) Pageable pageable);

    @Operation(summary = "One of my returns",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "The return",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReturnRequestResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "RETURN_REQUEST_NOT_FOUND - unknown, or another user's",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<ReturnRequestResponseDto> getMineByUuid(@Parameter(description = "UUID of the return") UUID uuid,
                                                           @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt);
}
