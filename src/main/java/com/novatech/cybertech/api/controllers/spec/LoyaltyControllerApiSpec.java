package com.novatech.cybertech.api.controllers.spec;

import com.novatech.cybertech.api.error.model.ErrorResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltySummaryResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTierResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTransactionResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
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

import java.util.List;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@Tag(name = "Loyalty", description = "Loyalty points of the connected user and the rewards catalogue")
public interface LoyaltyControllerApiSpec {

    @Operation(summary = "My loyalty points",
            description = "1 point per euro paid for the products (after discount, without shipping, rounded down). "
                    + "Points of a paid order are pending until it is delivered (about 1 hour after shipping), then "
                    + "available for 12 months. A canceled order never earns points. unlockedTierKeys lists the "
                    + "rewards the available points can pay for. A user who never earned points gets zeros.",
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Points summary",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = LoyaltySummaryResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - User not logged in",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<LoyaltySummaryResponseDto> getMySummary(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt);

    @Operation(summary = "My points history (paginated)",
            description = "Movements of the connected user's points, as a PagedModel ({content, page}): EARN (delivered "
                    + "order), REDEEM (reward used), REDEEM_CANCELED (points given back), EXPIRE. Pending points are not "
                    + "movements yet: see GET /loyalty/me. Defaults: page=0, size=20, sort=occurredAt,desc.",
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
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<Page<LoyaltyTransactionResponseDto>> getMyHistory(
            @Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
            @Parameter(hidden = true) Pageable pageable);

    @Operation(summary = "Loyalty rewards catalogue (public)",
            description = "Active tiers by required points. A reward costs its requiredPoints and is never combined with "
                    + "a discount campaign.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Active tiers",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, array = @ArraySchema(schema = @Schema(implementation = LoyaltyTierResponseDto.class)))),
                    @ApiResponse(responseCode = "500", description = "Internal Server Error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<List<LoyaltyTierResponseDto>> getTiers();
}
