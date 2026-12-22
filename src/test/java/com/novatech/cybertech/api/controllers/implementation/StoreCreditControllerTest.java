package com.novatech.cybertech.api.controllers.implementation;

import com.novatech.cybertech.api.controllers.TestSecurityConfig;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditSummaryResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
import com.novatech.cybertech.entities.enums.StoreCreditTransactionType;
import com.novatech.cybertech.fixtures.support.JwtTestUtils;
import com.novatech.cybertech.services.core.StoreCreditService;
import org.junit.jupiter.api.Test;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Unit tests for {@link StoreCreditController} (same shape as {@code LoyaltyControllerTest}). */
@Import({TestSecurityConfig.class})
@WebMvcTest(value = StoreCreditController.class)
class StoreCreditControllerTest {

    private static final String ME = "/api/v1/services/store-credit/me";
    private static final String HISTORY = ME + "/history";
    private static final String KEYCLOAK_ID = "kc-store-credit";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    StoreCreditService storeCreditService;

    @Test
    void me_returnsTheBalanceAndTheNextExpiry() throws Exception {
        when(storeCreditService.getMySummary(KEYCLOAK_ID)).thenReturn(StoreCreditSummaryResponseDto.builder()
                .balance(new BigDecimal("519.00")).currency("EUR").nextExpiringAmount(new BigDecimal("19.00"))
                .nextExpiryAt(LocalDateTime.of(2027, 12, 17, 10, 0)).build());

        mockMvc.perform(get(ME).with(JwtTestUtils.jwtUser(KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(519.0))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.nextExpiringAmount").value(19.0))
                .andExpect(jsonPath("$.nextExpiryAt").value("2027-12-17T10:00:00"));
    }

    @Test
    void me_anonymous_returns401() throws Exception {
        mockMvc.perform(get(ME).accept(APPLICATION_JSON)).andExpect(status().isUnauthorized());
        verifyNoInteractions(storeCreditService);
    }

    @Test
    void history_defaultsToPage0Size20SortedByOccurredAtDesc() throws Exception {
        final UUID returnUuid = UUID.randomUUID();
        when(storeCreditService.getMyHistory(eq(KEYCLOAK_ID), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(
                StoreCreditTransactionResponseDto.builder().type(StoreCreditTransactionType.CREDIT).typeLabel("Bon d'achat d'un retour")
                        .amount(new BigDecimal("519.00")).remainingAmount(new BigDecimal("519.00")).returnUuid(returnUuid).build())));

        mockMvc.perform(get(HISTORY).with(JwtTestUtils.jwtUser(KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].type").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].amount").value(519.0))
                .andExpect(jsonPath("$.content[0].returnUuid").value(returnUuid.toString()));

        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(storeCreditService).getMyHistory(eq(KEYCLOAK_ID), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("occurredAt").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void history_anonymous_returns401() throws Exception {
        mockMvc.perform(get(HISTORY).accept(APPLICATION_JSON)).andExpect(status().isUnauthorized());
        verifyNoInteractions(storeCreditService);
    }
}
