package com.novatech.cybertech.api.controllers.implementation.invoices;

import com.novatech.cybertech.api.controllers.TestSecurityConfig;
import com.novatech.cybertech.api.controllers.implementation.InvoiceController;
import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.dto.response.invoice.InvoiceResponseDto;
import com.novatech.cybertech.exceptions.InvoiceNotFoundException;
import com.novatech.cybertech.exceptions.InvoicePdfNotReadyException;
import com.novatech.cybertech.services.core.InvoiceService;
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

import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtAdmin;
import static com.novatech.cybertech.fixtures.support.JwtTestUtils.jwtUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_PDF;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code @WebMvcTest} slice of {@link InvoiceController} (shape of {@code ReviewCrudControllerTest}). */
@Import({TestSecurityConfig.class})
@WebMvcTest(value = InvoiceController.class)
class InvoiceControllerTest {

    private static final String MY_INVOICES_ENDPOINT = "/api/v1/services/invoices/mine";
    private static final String PDF_ENDPOINT = "/api/v1/services/invoices/{uuid}/pdf";
    private static final String KEYCLOAK_ID = "kc-invoices";
    private static final UUID INVOICE_UUID = UUID.fromString("0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b");
    private static final String NUMBER = "FA-2026-000001";
    private static final String ERROR_CODE = "$.errorCode";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    InvoiceService invoiceService;

    @Test
    void getMine_returnsThePageWithDefaultsIssuedAtDesc() throws Exception {
        final InvoiceResponseDto invoice = InvoiceResponseDto.builder().uuid(INVOICE_UUID).number(NUMBER)
                .issuedAt(LocalDateTime.of(2026, 12, 17, 10, 0)).totalInclTax(new BigDecimal("120.00")).currency("EUR")
                .pdfAvailable(true).build();
        when(invoiceService.findMine(eq(KEYCLOAK_ID), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(invoice)));

        mockMvc.perform(get(MY_INVOICES_ENDPOINT).with(jwtUser(KEYCLOAK_ID)).accept(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].number").value(NUMBER))
                .andExpect(jsonPath("$.content[0].pdfAvailable").value(true));

        final ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(invoiceService).findMine(eq(KEYCLOAK_ID), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort().getOrderFor("issuedAt").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void getMine_anonymous_returns401() throws Exception {
        mockMvc.perform(get(MY_INVOICES_ENDPOINT)).andExpect(status().isUnauthorized());
        verifyNoInteractions(invoiceService);
    }

    @Test
    void getPdf_returnsTheStoredPdfAsAttachment() throws Exception {
        final byte[] bytes = {37, 80, 68, 70};
        when(invoiceService.getPdf(INVOICE_UUID, KEYCLOAK_ID, false)).thenReturn(new InvoicePdf(NUMBER + ".pdf", bytes));

        mockMvc.perform(get(PDF_ENDPOINT, INVOICE_UUID).with(jwtUser(KEYCLOAK_ID)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"" + NUMBER + ".pdf\""))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void getPdf_admin_isPassedAsAdmin() throws Exception {
        when(invoiceService.getPdf(INVOICE_UUID, KEYCLOAK_ID, true)).thenReturn(new InvoicePdf(NUMBER + ".pdf", new byte[]{1}));

        mockMvc.perform(get(PDF_ENDPOINT, INVOICE_UUID).with(jwtAdmin(KEYCLOAK_ID)))
                .andExpect(status().isOk());

        verify(invoiceService).getPdf(INVOICE_UUID, KEYCLOAK_ID, true);
    }

    @Test
    void getPdf_unknownOrOtherUsers_returns404() throws Exception {
        when(invoiceService.getPdf(INVOICE_UUID, KEYCLOAK_ID, false)).thenThrow(new InvoiceNotFoundException("not found"));

        mockMvc.perform(get(PDF_ENDPOINT, INVOICE_UUID).with(jwtUser(KEYCLOAK_ID)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath(ERROR_CODE).value("INVOICE_NOT_FOUND"));
    }

    @Test
    void getPdf_notRenderedYet_returns409() throws Exception {
        when(invoiceService.getPdf(INVOICE_UUID, KEYCLOAK_ID, false)).thenThrow(new InvoicePdfNotReadyException("not ready"));

        mockMvc.perform(get(PDF_ENDPOINT, INVOICE_UUID).with(jwtUser(KEYCLOAK_ID)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath(ERROR_CODE).value("INVOICE_PDF_NOT_READY"));
    }

    @Test
    void getPdf_anonymous_returns401() throws Exception {
        mockMvc.perform(get(PDF_ENDPOINT, INVOICE_UUID)).andExpect(status().isUnauthorized());
        verifyNoInteractions(invoiceService);
    }
}
