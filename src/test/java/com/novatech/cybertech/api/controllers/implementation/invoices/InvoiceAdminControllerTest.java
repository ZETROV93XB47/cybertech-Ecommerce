package com.novatech.cybertech.api.controllers.implementation.invoices;

import com.novatech.cybertech.api.controllers.TestSecurityConfig;
import com.novatech.cybertech.api.controllers.implementation.InvoiceAdminController;
import com.novatech.cybertech.dto.response.invoice.InvoiceResponseDto;
import com.novatech.cybertech.services.core.InvoiceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtAdmin;
import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtUser;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code @WebMvcTest} slice of {@link InvoiceAdminController}. */
@Import({TestSecurityConfig.class})
@WebMvcTest(value = InvoiceAdminController.class)
class InvoiceAdminControllerTest {

    private static final String ADMIN_INVOICES_ENDPOINT = "/api/v1/services/admin/invoices";
    private static final String ADMIN_ID = "kc-admin";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    InvoiceService invoiceService;

    @Test
    void getAll_passesTheDateRange() throws Exception {
        when(invoiceService.findAll(any(), any(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(InvoiceResponseDto.builder().number("FA-2026-000001").build())));

        mockMvc.perform(get(ADMIN_INVOICES_ENDPOINT).param("from", "2026-12-01").param("to", "2026-12-31").with(jwtAdmin(ADMIN_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].number").value("FA-2026-000001"));

        verify(invoiceService).findAll(eq(LocalDate.of(2026, 12, 1)), eq(LocalDate.of(2026, 12, 31)), any(Pageable.class));
    }

    @Test
    void getAll_withoutRange_passesNulls() throws Exception {
        when(invoiceService.findAll(any(), any(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get(ADMIN_INVOICES_ENDPOINT).with(jwtAdmin(ADMIN_ID))).andExpect(status().isOk());

        verify(invoiceService).findAll(isNull(), isNull(), any(Pageable.class));
    }

    @Test
    void getAll_badDate_returns400() throws Exception {
        mockMvc.perform(get(ADMIN_INVOICES_ENDPOINT).param("from", "17/12/2026").with(jwtAdmin(ADMIN_ID)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(invoiceService);
    }

    @Test
    void getAll_user_returns403() throws Exception {
        mockMvc.perform(get(ADMIN_INVOICES_ENDPOINT).with(jwtUser("kc-user"))).andExpect(status().isForbidden());
        verifyNoInteractions(invoiceService);
    }
}
