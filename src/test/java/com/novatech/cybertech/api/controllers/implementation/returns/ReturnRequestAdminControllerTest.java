package com.novatech.cybertech.api.controllers.implementation.returns;

import com.novatech.cybertech.api.controllers.TestSecurityConfig;
import com.novatech.cybertech.api.controllers.implementation.ReturnRequestAdminController;
import com.novatech.cybertech.api.error.ErrorManagementController;
import com.novatech.cybertech.dto.request.returns.ReturnRejectionRequestDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.exceptions.InvalidReturnStatusTransitionException;
import com.novatech.cybertech.exceptions.ReturnRequestNotFoundException;
import com.novatech.cybertech.services.core.ReturnRequestService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtAdmin;
import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtUser;
import static com.novatech.cybertech.utils.TestUtils.asJsonString;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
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

/** {@code @WebMvcTest} slice of {@link ReturnRequestAdminController} (shape of {@code OrderManagementAdminControllerTest}). */
@Import({TestSecurityConfig.class, ErrorManagementController.class})
@WebMvcTest(value = ReturnRequestAdminController.class)
class ReturnRequestAdminControllerTest {

    private static final String ADMIN_RETURNS_ENDPOINT = "/api/v1/services/admin/returns";
    private static final String APPROVE_ENDPOINT = ADMIN_RETURNS_ENDPOINT + "/{uuid}/approve";
    private static final String REJECT_ENDPOINT = ADMIN_RETURNS_ENDPOINT + "/{uuid}/reject";
    private static final String ADMIN_KEYCLOAK_ID = "kc-admin";
    private static final String USER_KEYCLOAK_ID = "kc-user";
    private static final UUID RETURN_UUID = UUID.fromString("0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a60");
    private static final String ERROR_CODE = "$.errorCode";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ReturnRequestService returnRequestService;

    @Test
    @SuppressWarnings("unchecked")
    void getAll_asAdmin_forwardsTheStatusFilterAndTheDefaultPage() throws Exception {
        final ReturnRequestResponseDto response = ReturnRequestControllerTest.aResponse();
        when(returnRequestService.findAll(any(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(response)));

        mockMvc.perform(get(ADMIN_RETURNS_ENDPOINT).param("status", "REQUESTED", "APPROVED")
                        .with(jwtAdmin(ADMIN_KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].uuid").value(response.getUuid().toString()))
                .andExpect(jsonPath("$.page.totalElements").value(1));

        final ArgumentCaptor<Set<ReturnStatus>> statuses = ArgumentCaptor.forClass(Set.class);
        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(returnRequestService).findAll(statuses.capture(), pageable.capture());
        assertThat(statuses.getValue()).containsExactlyInAnyOrder(ReturnStatus.REQUESTED, ReturnStatus.APPROVED);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("requestedAt").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void getAll_withoutFilter_passesNull() throws Exception {
        when(returnRequestService.findAll(isNull(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(ADMIN_RETURNS_ENDPOINT).with(jwtAdmin(ADMIN_KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isOk());

        verify(returnRequestService).findAll(isNull(), any(Pageable.class));
    }

    @Test
    void getAll_unknownStatus_returns400() throws Exception {
        mockMvc.perform(get(ADMIN_RETURNS_ENDPOINT).param("status", "LOST").with(jwtAdmin(ADMIN_KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(returnRequestService);
    }

    @Test
    void getAll_asUser_returns403() throws Exception {
        mockMvc.perform(get(ADMIN_RETURNS_ENDPOINT).with(jwtUser(USER_KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isForbidden());
        verifyNoInteractions(returnRequestService);
    }

    @Test
    void getAll_anonymous_returns401() throws Exception {
        mockMvc.perform(get(ADMIN_RETURNS_ENDPOINT).accept(APPLICATION_JSON)).andExpect(status().isUnauthorized());
    }

    @Test
    void approve_asAdmin_returns200WithTheReturn() throws Exception {
        final ReturnRequestResponseDto response = ReturnRequestControllerTest.aResponse();
        when(returnRequestService.approve(RETURN_UUID)).thenReturn(response);

        mockMvc.perform(post(APPROVE_ENDPOINT, RETURN_UUID).with(jwtAdmin(ADMIN_KEYCLOAK_ID)).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().json(asJsonString(response), STRICT));
    }

    @Test
    void approve_unknown_returns404() throws Exception {
        when(returnRequestService.approve(RETURN_UUID)).thenThrow(new ReturnRequestNotFoundException("none"));

        mockMvc.perform(post(APPROVE_ENDPOINT, RETURN_UUID).with(jwtAdmin(ADMIN_KEYCLOAK_ID)).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath(ERROR_CODE).value("RETURN_REQUEST_NOT_FOUND"));
    }

    @Test
    void approve_notRequested_returns409() throws Exception {
        when(returnRequestService.approve(RETURN_UUID)).thenThrow(new InvalidReturnStatusTransitionException("rejected"));

        mockMvc.perform(post(APPROVE_ENDPOINT, RETURN_UUID).with(jwtAdmin(ADMIN_KEYCLOAK_ID)).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_RETURN_STATUS_TRANSITION"));
    }

    @Test
    void approve_decidedConcurrently_returns409() throws Exception {
        when(returnRequestService.approve(RETURN_UUID)).thenThrow(new OptimisticLockingFailureException("race"));

        mockMvc.perform(post(APPROVE_ENDPOINT, RETURN_UUID).with(jwtAdmin(ADMIN_KEYCLOAK_ID)).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("CONCURRENT_MODIFICATION"));
    }

    @Test
    void approve_asUser_returns403() throws Exception {
        mockMvc.perform(post(APPROVE_ENDPOINT, RETURN_UUID).with(jwtUser(USER_KEYCLOAK_ID)).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isForbidden());
        verifyNoInteractions(returnRequestService);
    }

    @Test
    void approve_anonymous_returns401() throws Exception {
        mockMvc.perform(post(APPROVE_ENDPOINT, RETURN_UUID).with(csrf()).accept(APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reject_asAdmin_forwardsTheReason() throws Exception {
        final ReturnRequestResponseDto response = ReturnRequestControllerTest.aResponse();
        when(returnRequestService.reject(RETURN_UUID, "Used product")).thenReturn(response);

        mockMvc.perform(post(REJECT_ENDPOINT, RETURN_UUID).with(jwtAdmin(ADMIN_KEYCLOAK_ID)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON)
                        .content(asJsonString(ReturnRejectionRequestDto.builder().reason("Used product").build())))
                .andExpect(status().isOk())
                .andExpect(content().json(asJsonString(response), STRICT));
    }

    @Test
    void reject_blankReason_returns400() throws Exception {
        mockMvc.perform(post(REJECT_ENDPOINT, RETURN_UUID).with(jwtAdmin(ADMIN_KEYCLOAK_ID)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON)
                        .content(asJsonString(ReturnRejectionRequestDto.builder().reason("  ").build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"));
        verifyNoInteractions(returnRequestService);
    }

    @Test
    void reject_tooLongReason_returns400() throws Exception {
        mockMvc.perform(post(REJECT_ENDPOINT, RETURN_UUID).with(jwtAdmin(ADMIN_KEYCLOAK_ID)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON)
                        .content(asJsonString(ReturnRejectionRequestDto.builder().reason("x".repeat(501)).build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_REQUEST"));
        verifyNoInteractions(returnRequestService);
    }

    @Test
    void reject_notRequested_returns409() throws Exception {
        when(returnRequestService.reject(RETURN_UUID, "late")).thenThrow(new InvalidReturnStatusTransitionException("approved"));

        mockMvc.perform(post(REJECT_ENDPOINT, RETURN_UUID).with(jwtAdmin(ADMIN_KEYCLOAK_ID)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON)
                        .content(asJsonString(ReturnRejectionRequestDto.builder().reason("late").build())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("INVALID_RETURN_STATUS_TRANSITION"));
    }

    @Test
    void reject_asUser_returns403() throws Exception {
        mockMvc.perform(post(REJECT_ENDPOINT, RETURN_UUID).with(jwtUser(USER_KEYCLOAK_ID)).with(csrf())
                        .contentType(APPLICATION_JSON).accept(APPLICATION_JSON)
                        .content(asJsonString(ReturnRejectionRequestDto.builder().reason("no").build())))
                .andExpect(status().isForbidden());
        verifyNoInteractions(returnRequestService);
    }
}
