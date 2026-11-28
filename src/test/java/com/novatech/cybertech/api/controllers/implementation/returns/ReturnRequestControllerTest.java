package com.novatech.cybertech.api.controllers.implementation.returns;

import com.novatech.cybertech.api.controllers.TestSecurityConfig;
import com.novatech.cybertech.api.controllers.implementation.ReturnRequestController;
import com.novatech.cybertech.dto.request.returns.ReturnItemRequestDto;
import com.novatech.cybertech.dto.request.returns.ReturnRequestCreateDto;
import com.novatech.cybertech.dto.response.returns.ReturnItemResponseDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.enums.ReturnReason;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.exceptions.OrderDoesntBelongsToUserException;
import com.novatech.cybertech.exceptions.OrderNotFoundException;
import com.novatech.cybertech.exceptions.OrderNotReturnableException;
import com.novatech.cybertech.exceptions.ReturnItemNotInOrderException;
import com.novatech.cybertech.exceptions.ReturnQuantityExceededException;
import com.novatech.cybertech.exceptions.ReturnRequestNotFoundException;
import com.novatech.cybertech.exceptions.ReturnWindowExpiredException;
import com.novatech.cybertech.services.core.ReturnRequestService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtUser;
import static com.novatech.cybertech.utils.TestUtils.asJsonString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.json.JsonCompareMode.STRICT;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code @WebMvcTest} slice of {@link ReturnRequestController} (shape of {@code ReviewCrudControllerTest}). */
@Import({TestSecurityConfig.class})
@WebMvcTest(value = ReturnRequestController.class)
class ReturnRequestControllerTest {

    private static final String RETURNS_ENDPOINT = "/api/v1/services/returns";
    private static final String MY_RETURNS_ENDPOINT = RETURNS_ENDPOINT + "/mine";
    private static final String MY_RETURN_ENDPOINT = RETURNS_ENDPOINT + "/{uuid}";
    private static final String KEYCLOAK_ID = "kc-returns";
    private static final UUID ORDER_UUID = UUID.fromString("0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b");
    private static final UUID ORDER_ITEM_UUID = UUID.fromString("0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5c");
    private static final String ERROR_CODE = "$.errorCode";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ReturnRequestService returnRequestService;

    @Test
    void requestReturn_returns201WithTheReturn() throws Exception {
        final ReturnRequestResponseDto response = aResponse();
        when(returnRequestService.requestReturn(eq(KEYCLOAK_ID), any(ReturnRequestCreateDto.class))).thenReturn(response);

        mockMvc.perform(post(RETURNS_ENDPOINT).with(jwtUser(KEYCLOAK_ID)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON)
                        .content(asJsonString(aValidRequest())))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(APPLICATION_JSON))
                .andExpect(content().json(asJsonString(response), STRICT));

        final ArgumentCaptor<ReturnRequestCreateDto> body = ArgumentCaptor.forClass(ReturnRequestCreateDto.class);
        verify(returnRequestService).requestReturn(eq(KEYCLOAK_ID), body.capture());
        assertThat(body.getValue()).isEqualTo(aValidRequest());
    }

    @Test
    void requestReturn_anonymous_returns401() throws Exception {
        mockMvc.perform(post(RETURNS_ENDPOINT).with(csrf()).contentType(APPLICATION_JSON).content(asJsonString(aValidRequest())))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(returnRequestService);
    }

    static Stream<Arguments> invalidRequests() {
        return Stream.of(
                Arguments.of("orderUuid", aValidRequest().toBuilder().orderUuid(null).build()),
                Arguments.of("items", aValidRequest().toBuilder().items(List.of()).build()),
                Arguments.of("items", aValidRequest().toBuilder().items(null).build()),
                Arguments.of("items[0].quantity", aValidRequest().toBuilder()
                        .items(List.of(ReturnItemRequestDto.builder().orderItemUuid(ORDER_ITEM_UUID).quantity(0).build())).build()),
                Arguments.of("items[0].orderItemUuid", aValidRequest().toBuilder()
                        .items(List.of(ReturnItemRequestDto.builder().quantity(1).build())).build()),
                Arguments.of("reason", aValidRequest().toBuilder().reason(null).build()),
                Arguments.of("comment", aValidRequest().toBuilder().comment("x".repeat(1001)).build()));
    }

    @ParameterizedTest(name = "invalid {0} -> 400 INVALID_REQUEST")
    @MethodSource("invalidRequests")
    void requestReturn_invalidBody_returns400(final String field, final ReturnRequestCreateDto request) throws Exception {
        mockMvc.perform(post(RETURNS_ENDPOINT).with(jwtUser(KEYCLOAK_ID)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON).content(asJsonString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value(field));
        verifyNoInteractions(returnRequestService);
    }

    @Test
    void requestReturn_unknownReason_returns400() throws Exception {
        final String body = asJsonString(aValidRequest()).replace("WITHDRAWAL", "BORED");

        mockMvc.perform(post(RETURNS_ENDPOINT).with(jwtUser(KEYCLOAK_ID)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(returnRequestService);
    }

    static Stream<Arguments> serviceErrors() {
        return Stream.of(
                Arguments.of(new OrderNotFoundException("no"), 404, "ORDER_NOT_FOUND"),
                Arguments.of(new OrderDoesntBelongsToUserException("not yours"), 403, "ORDER_DOESNT_BELONGS_TO_USER"),
                Arguments.of(new OrderNotReturnableException("not delivered"), 409, "ORDER_NOT_RETURNABLE"),
                Arguments.of(new ReturnWindowExpiredException("too late"), 409, "RETURN_WINDOW_EXPIRED"),
                Arguments.of(new ReturnItemNotInOrderException("other order"), 400, "RETURN_ITEM_NOT_IN_ORDER"),
                Arguments.of(new ReturnQuantityExceededException("too many"), 409, "RETURN_QUANTITY_EXCEEDED"));
    }

    @ParameterizedTest(name = "{2} -> {1}")
    @MethodSource("serviceErrors")
    void requestReturn_serviceErrorsAreMapped(final RuntimeException error, final int httpStatus, final String errorCode) throws Exception {
        when(returnRequestService.requestReturn(eq(KEYCLOAK_ID), any(ReturnRequestCreateDto.class))).thenThrow(error);

        mockMvc.perform(post(RETURNS_ENDPOINT).with(jwtUser(KEYCLOAK_ID)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON).content(asJsonString(aValidRequest())))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath(ERROR_CODE).value(errorCode))
                .andExpect(jsonPath("$.message").value(error.getMessage()));
    }

    @Test
    void getMine_defaultsToPage0Size20SortedByRequestedAtDesc() throws Exception {
        final ReturnRequestResponseDto response = aResponse();
        when(returnRequestService.findMine(eq(KEYCLOAK_ID), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(response)));

        mockMvc.perform(get(MY_RETURNS_ENDPOINT).with(jwtUser(KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].uuid").value(response.getUuid().toString()))
                .andExpect(jsonPath("$.content[0].statusLabel").value(ReturnStatus.APPROVED.getLabel()))
                .andExpect(jsonPath("$.page.totalElements").value(1));

        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(returnRequestService).findMine(eq(KEYCLOAK_ID), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("requestedAt").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void getMine_anonymous_returns401() throws Exception {
        mockMvc.perform(get(MY_RETURNS_ENDPOINT).accept(APPLICATION_JSON)).andExpect(status().isUnauthorized());
        verifyNoInteractions(returnRequestService);
    }

    @Test
    void getMineByUuid_returns200() throws Exception {
        final ReturnRequestResponseDto response = aResponse();
        when(returnRequestService.getMine(KEYCLOAK_ID, response.getUuid())).thenReturn(response);

        mockMvc.perform(get(MY_RETURN_ENDPOINT, response.getUuid()).with(jwtUser(KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().json(asJsonString(response), STRICT));
    }

    @Test
    void getMineByUuid_notMine_returns404() throws Exception {
        final UUID uuid = UUID.randomUUID();
        when(returnRequestService.getMine(KEYCLOAK_ID, uuid)).thenThrow(new ReturnRequestNotFoundException("none"));

        mockMvc.perform(get(MY_RETURN_ENDPOINT, uuid).with(jwtUser(KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath(ERROR_CODE).value("RETURN_REQUEST_NOT_FOUND"));
    }

    @Test
    void getMineByUuid_notAUuid_returns400() throws Exception {
        mockMvc.perform(get(MY_RETURN_ENDPOINT, "not-a-uuid").with(jwtUser(KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(returnRequestService);
    }

    @Test
    void getMineByUuid_anonymous_returns401() throws Exception {
        mockMvc.perform(get(MY_RETURN_ENDPOINT, UUID.randomUUID()).accept(APPLICATION_JSON)).andExpect(status().isUnauthorized());
    }

    private static ReturnRequestCreateDto aValidRequest() {
        return ReturnRequestCreateDto.builder()
                .orderUuid(ORDER_UUID)
                .items(List.of(ReturnItemRequestDto.builder().orderItemUuid(ORDER_ITEM_UUID).quantity(1).build()))
                .reason(ReturnReason.WITHDRAWAL)
                .comment("Changed my mind")
                .build();
    }

    static ReturnRequestResponseDto aResponse() {
        final LocalDateTime requestedAt = LocalDateTime.of(2026, 11, 28, 10, 15, 30);
        return ReturnRequestResponseDto.builder()
                .uuid(UUID.fromString("0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a60"))
                .orderUuid(ORDER_UUID)
                .status(ReturnStatus.APPROVED)
                .statusLabel(ReturnStatus.APPROVED.getLabel())
                .reason(ReturnReason.WITHDRAWAL)
                .reasonLabel(ReturnReason.WITHDRAWAL.getLabel())
                .comment("Changed my mind")
                .items(List.of(ReturnItemResponseDto.builder().orderItemUuid(ORDER_ITEM_UUID)
                        .productUuid(UUID.fromString("0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a61")).productName("Laptop")
                        .quantity(1).unitPrice(new BigDecimal("999.00")).build()))
                .trackingNumber("RET-DHL-0123456789AB")
                .carrier(ShippingProvider.DHL)
                .requestedAt(requestedAt)
                .approvedAt(requestedAt)
                .build();
    }
}
