package com.novatech.cybertech.api.controllers.implementation;

import com.novatech.cybertech.api.controllers.TestSecurityConfig;
import com.novatech.cybertech.dto.response.loyalty.LoyaltySummaryResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTierResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTransactionResponseDto;
import com.novatech.cybertech.dto.response.loyalty.PendingLoyaltyPointsDto;
import com.novatech.cybertech.entities.enums.LoyaltyTransactionType;
import com.novatech.cybertech.entities.enums.OrderStatus;
import com.novatech.cybertech.fixtures.support.JwtTestUtils;
import com.novatech.cybertech.services.core.LoyaltyService;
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

/** Unit tests for {@link LoyaltyController} (same shape as {@code StockAlertControllerTest}). */
@Import({TestSecurityConfig.class})
@WebMvcTest(value = LoyaltyController.class)
class LoyaltyControllerTest {

    private static final String BASE = "/api/v1/services/loyalty";
    private static final String ME = BASE + "/me";
    private static final String HISTORY = ME + "/history";
    private static final String TIERS = BASE + "/tiers";
    private static final String KEYCLOAK_ID = "kc-loyal";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    LoyaltyService loyaltyService;

    @Test
    void me_returnsTheSummary() throws Exception {
        final UUID orderUuid = UUID.randomUUID();
        when(loyaltyService.getMySummary(KEYCLOAK_ID)).thenReturn(LoyaltySummaryResponseDto.builder()
                .availablePoints(1_200).pendingPoints(80)
                .pendingOrders(List.of(PendingLoyaltyPointsDto.builder().orderUuid(orderUuid).orderStatus(OrderStatus.SHIPPED).points(80).build()))
                .nextExpiringPoints(300).unlockedTierKeys(List.of("BRONZE", "SILVER")).tiers(List.of()).build());

        mockMvc.perform(get(ME).with(JwtTestUtils.jwtUser(KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availablePoints").value(1_200))
                .andExpect(jsonPath("$.pendingPoints").value(80))
                .andExpect(jsonPath("$.pendingOrders[0].orderUuid").value(orderUuid.toString()))
                .andExpect(jsonPath("$.pendingOrders[0].orderStatus").value("SHIPPED"))
                .andExpect(jsonPath("$.nextExpiringPoints").value(300))
                .andExpect(jsonPath("$.unlockedTierKeys[1]").value("SILVER"));
    }

    @Test
    void me_anonymous_returns401() throws Exception {
        mockMvc.perform(get(ME).accept(APPLICATION_JSON)).andExpect(status().isUnauthorized());
        verifyNoInteractions(loyaltyService);
    }

    @Test
    void history_defaultsToPage0Size20SortedByOccurredAtDesc() throws Exception {
        when(loyaltyService.getMyHistory(eq(KEYCLOAK_ID), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(
                LoyaltyTransactionResponseDto.builder().type(LoyaltyTransactionType.EARN).points(249).build())));

        mockMvc.perform(get(HISTORY).with(JwtTestUtils.jwtUser(KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].type").value("EARN"))
                .andExpect(jsonPath("$.content[0].points").value(249));

        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(loyaltyService).getMyHistory(eq(KEYCLOAK_ID), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isZero();
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("occurredAt").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void history_anonymous_returns401() throws Exception {
        mockMvc.perform(get(HISTORY).accept(APPLICATION_JSON)).andExpect(status().isUnauthorized());
    }

    @Test
    void tiers_arePublic() throws Exception {
        when(loyaltyService.getTiers()).thenReturn(List.of(LoyaltyTierResponseDto.builder().tierKey("DIAMOND").requiredPoints(10_000)
                .percentage(new BigDecimal("10.00")).freeShipping(true).build()));

        mockMvc.perform(get(TIERS).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tierKey").value("DIAMOND"))
                .andExpect(jsonPath("$[0].requiredPoints").value(10_000))
                .andExpect(jsonPath("$[0].freeShipping").value(true));
    }
}
