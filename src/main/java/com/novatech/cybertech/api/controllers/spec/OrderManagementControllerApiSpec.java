package com.novatech.cybertech.api.controllers.spec;

import com.novatech.cybertech.api.error.model.ErrorResponseDto;
import com.novatech.cybertech.dto.request.order.OrderCancellationRequestDto;
import com.novatech.cybertech.dto.request.order.OrderPlacingRequestDto;
import com.novatech.cybertech.dto.request.order.OrderQuoteRequestDto;
import com.novatech.cybertech.dto.request.order.OrderUpdateRequestDto;
import com.novatech.cybertech.dto.response.order.OrderQuoteResponseDto;
import com.novatech.cybertech.dto.response.order.OrderResponseDto;
import com.novatech.cybertech.dto.response.order.OrderStatusDto;
import com.novatech.cybertech.entities.enums.OrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Set;
import java.util.UUID;

import static com.novatech.cybertech.api.controllers.spec.ApiErrorExamples.*;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@Tag(name = "Order", description = "Endpoints for placing, retrying, retrieving, updating, cancelling and deleting orders")
public interface OrderManagementControllerApiSpec {

    @Operation(
            summary = "Place a new order (authenticated users only)",
            description = """
                    Creates a new order for the authenticated user.
                    The request must include the list of products to purchase, quantities,
                    shipping address, and payment type.
                    Requires a valid JWT token in the Authorization header (Bearer token).
                    VAT: prices are VAT-inclusive, so the VAT never changes `totalAmount`. The order
                    freezes each line's `vatRate` (its category's current rate) and the VAT of what is
                    paid (`totalExclTax`, `totalVat`, `vatBreakdown`: discount allocated pro rata to the
                    rates, shipping taxed at the main rate).
                    """,
            security = @SecurityRequirement(name = "keycloak"),
            requestBody = @RequestBody(
                    description = "Order creation data for the currently authenticated user.",
                    required = true,
                    content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderPlacingRequestDto.class))
            ),
            responses = {
                    @ApiResponse(responseCode = "201", description = "Order placed successfully", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid request or validation error" + LOYALTY_REWARD_NOT_COMBINABLE_DESCRIPTION, content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = LOYALTY_TIER_NOT_FOUND_DESCRIPTION, content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - JWT token missing or invalid", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - user not allowed to perform this operation", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = NOT_ENOUGH_STOCK_DESCRIPTION + DISCOUNT_USAGE_LIMIT_DESCRIPTION + LOYALTY_REWARD_CONFLICT_DESCRIPTION, content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class), examples = @ExampleObject(name = NOT_ENOUGH_STOCK_EXAMPLE_NAME, value = NOT_ENOUGH_STOCK_EXAMPLE))),
                    @ApiResponse(responseCode = "500", description = "Internal server error while placing the order", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            }
    )
    ResponseEntity<OrderResponseDto> placeOrder(
            @Parameter(description = "OrderPlacingRequestDto for placing order", required = true) final OrderPlacingRequestDto orderPlacingRequestDto,
            @Parameter(hidden = true) final Jwt jwt
    );

    @Operation(
            summary = "Quote the order the caller's cart would make (authenticated users only)",
            description = """
                    Prices the caller's server-side cart (lines and current product prices come from
                    the cart, never from the body) with the given shipping options and campaign,
                    exactly like placing the order would: `totalAmount` equals the total of the order
                    placed right after with the same options. No side effect: no order, no stock
                    reservation, no payment. `discountApplied` is false when there is no campaign or
                    when the subtotal is below the campaign's `minOrderAmount`.
                    `totalExclTax`, `totalVat` and `vatBreakdown` split `totalAmount` by VAT rate,
                    exactly as the placed order will.
                    Same rate limit as the cart endpoints.
                    """,
            security = @SecurityRequirement(name = "keycloak"),
            requestBody = @RequestBody(
                    description = "Shipping options and campaign (discountKey defaults to NO_DISCOUNT).",
                    required = true,
                    content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderQuoteRequestDto.class))
            ),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Quote computed", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderQuoteResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "Validation error, or unknown / inactive campaign (DISCOUNT_TYPE_NOT_ACTIVE)" + LOYALTY_REWARD_NOT_COMBINABLE_DESCRIPTION, content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = LOYALTY_TIER_NOT_FOUND_DESCRIPTION, content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - JWT token missing or invalid", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = "The cart is empty (CART_IS_EMPTY)" + DISCOUNT_USAGE_LIMIT_DESCRIPTION + LOYALTY_REWARD_CONFLICT_DESCRIPTION, content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "429", description = "Too many requests (TOO_MANY_REQUESTS), see Retry-After", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            }
    )
    ResponseEntity<OrderQuoteResponseDto> quote(
            @Parameter(description = "OrderQuoteRequestDto with the shipping options and campaign", required = true) final OrderQuoteRequestDto orderQuoteRequestDto,
            @Parameter(hidden = true) final Jwt jwt
    );


    @Operation(
            summary = "Cancel an existing order (authenticated users only)",
            description = """
                    Cancels an order identified by its UUID.
                    The operation is allowed only if the order belongs to the authenticated user and is in a cancellable state.
                    Requires a valid JWT token in the Authorization header (Bearer token).
                    """,
            security = @SecurityRequirement(name = "keycloak"),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Order cancelled successfully", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid order UUID or order cannot be cancelled", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - JWT token missing or invalid", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden - user not allowed to cancel this order", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "Order not found", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal server error while cancelling the order", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            }
    )
    OrderResponseDto cancelOrder(
            @Parameter(description = "DTO containing the UUID of the order to cancel", required = true) OrderCancellationRequestDto orderCancellationRequestDto,
            @Parameter(hidden = true) Jwt jwt
    );


    @Operation(
            summary = "Update an existing Order by UUID",
            description = """
                    Updates an existing order's details based on their unique UUID. Fields not provided will not be updated.
                    Prices: a line already in the order keeps the unit price it was ordered at when its quantity is unchanged or lower (a lower quantity is refunded at the price paid); a higher quantity reprices the whole line at the current price; a product added to the order is priced at the current price. The discount terms of the order are kept. The difference with what was paid is charged or refunded.
                    VAT: a line keeping its price keeps its frozen vatRate; a repriced or added line takes its category's current rate. totalExclTax, totalVat and vatBreakdown are recomputed.
                    """,
            security = @SecurityRequirement(name = "keycloak"),
            requestBody = @RequestBody(
                    description = "Order data for update. Only provide fields that need to be changed.",
                    required = true,
                    content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderUpdateRequestDto.class))),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Order updated successfully",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid input data / Validation error",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - JWT token missing or invalid",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Operation forbidden",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "Order not found",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = NOT_ENOUGH_STOCK_DESCRIPTION + LOYALTY_REWARD_UPDATE_MIN_DESCRIPTION, content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class), examples = @ExampleObject(name = NOT_ENOUGH_STOCK_EXAMPLE_NAME, value = NOT_ENOUGH_STOCK_EXAMPLE))),
                    @ApiResponse(responseCode = "500", description = "Internal server error during order update",
                            content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<OrderResponseDto> updateOrder(
            @Parameter(description = "DTO for updating an existing Order. Only provide fields that need to be changed.", required = true) OrderUpdateRequestDto orderUpdateRequestDto,
            @Parameter(hidden = true) Jwt jwt
    );

    @Operation(
            summary = "Retry payment for a failed order",
            description = "Retries the payment process for an order that is in PAYMENT_FAILED status. Checks stock availability before proceeding. The order is persisted as AWAITING_PAYMENT until the payment webhook settles it (PAID or PAYMENT_FAILED); a late failure of an earlier attempt no longer overwrites it.",
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "uuid", description = "The UUID of the order to retry payment for", required = true, schema = @Schema(implementation = UUID.class))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Payment retried: the order is AWAITING_PAYMENT until the payment webhook settles it", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid request or Order not in FAILED state", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "Order not found", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "409", description = NOT_ENOUGH_STOCK_DESCRIPTION, content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class), examples = @ExampleObject(name = NOT_ENOUGH_STOCK_EXAMPLE_NAME, value = NOT_ENOUGH_STOCK_EXAMPLE))),
                    @ApiResponse(responseCode = "500", description = "Internal server error", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<OrderResponseDto> retryPayment(
            @Parameter(description = "UUID of the order", required = true) final UUID orderUuid,
            @Parameter(hidden = true) final Jwt jwt
    );

    @Operation(summary = "Request a Order by UUID",
            description = "Fetches a Order's details based on their unique UUID.",
            parameters = {
                    @Parameter(name = "uuid", description = "UUID for searching a Order", required = true, schema = @Schema(implementation = UUID.class))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Order found successfully", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "Bad request", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - JWT token missing or invalid", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Operation forbidden", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "Order not found", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "500", description = "Internal server error", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<OrderResponseDto> getOrderByUuid(final UUID orderUuid, @Parameter(hidden = true) final Jwt jwt);


    @Operation(summary = "Get the current status of an order by UUID",
            description = "Lightweight status read for the order-confirmation polling loop after a Stripe payment. Ownership-checked at the service layer.",
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "uuid", description = "UUID of the order to read status for", required = true, schema = @Schema(implementation = UUID.class))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Order status retrieved successfully", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = OrderStatusDto.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - JWT token missing or invalid", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Operation forbidden - order does not belong to the authenticated user", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "404", description = "Order not found", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<OrderStatusDto> getOrderStatusByUuid(final UUID orderUuid, @Parameter(hidden = true) final Jwt jwt);


    @Operation(summary = "List the authenticated user's orders (paginated)",
            description = """
                    Frontend-gap #1 — paginated listing of every order belonging to the authenticated
                    user, optionally filtered by status. The user's identity is resolved from the JWT
                    subject so there is no IDOR risk: callers see only their own orders.
                    """,
            security = @SecurityRequirement(name = "keycloak"),
            parameters = {
                    @Parameter(name = "status", description = "Optional set of OrderStatus values to keep — repeat the query param to pass multiple values", required = false),
                    @Parameter(name = "page", description = "0-based page index (default 0)", required = false),
                    @Parameter(name = "size", description = "page size (default 20)", required = false)
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Page of orders for the caller", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = Page.class))),
                    @ApiResponse(responseCode = "401", description = "Unauthorized - JWT token missing or invalid", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class))),
                    @ApiResponse(responseCode = "403", description = "Operation forbidden", content = @Content(mediaType = APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponseDto.class)))
            })
    ResponseEntity<Page<OrderResponseDto>> getMyOrders(
            @Parameter(hidden = true) final Jwt jwt,
            @Parameter(hidden = true) final Pageable pageable,
            @Parameter(description = "Optional status filter") final Set<OrderStatus> status
    );

}
