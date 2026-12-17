package com.novatech.cybertech.api.controllers.implementation;

import com.novatech.cybertech.api.controllers.spec.InvoiceControllerApiSpec;
import com.novatech.cybertech.dto.data.InvoicePdf;
import com.novatech.cybertech.dto.response.invoice.InvoiceResponseDto;
import com.novatech.cybertech.services.core.InvoiceService;
import com.novatech.cybertech.utils.ControllerSecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.APP_API_VERSION;
import static com.novatech.cybertech.constants.CyberTechAppConstants.DEFAULT_PAGE_SIZE_INVOICES;
import static com.novatech.cybertech.constants.CyberTechAppConstants.INVOICES_DEFAULT_SORT_FIELD;
import static com.novatech.cybertech.constants.CyberTechAppConstants.INVOICE_CONTROLLER_BASE_PATH;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;
import static org.springframework.http.MediaType.APPLICATION_PDF_VALUE;

/** Invoices of the connected user. Every rule lives in {@link InvoiceService}. */
@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('USER') or hasRole('ADMIN')")
@RequestMapping(version = APP_API_VERSION, value = INVOICE_CONTROLLER_BASE_PATH)
public class InvoiceController implements InvoiceControllerApiSpec {

    private final InvoiceService invoiceService;

    @Override
    @GetMapping(value = "/mine", produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<Page<InvoiceResponseDto>> getMine(
            @AuthenticationPrincipal final Jwt jwt,
            @PageableDefault(size = DEFAULT_PAGE_SIZE_INVOICES, sort = INVOICES_DEFAULT_SORT_FIELD, direction = Sort.Direction.DESC) final Pageable pageable) {
        return ResponseEntity.ok(invoiceService.findMine(jwt.getSubject(), pageable));
    }

    @Override
    @GetMapping(value = "/{uuid}/pdf", produces = APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> getPdf(@PathVariable("uuid") final UUID uuid, @AuthenticationPrincipal final Jwt jwt) {
        final InvoicePdf pdf = invoiceService.getPdf(uuid, jwt.getSubject(), ControllerSecurityUtils.isCurrentCallerAdmin());
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(pdf.fileName()).build().toString())
                .body(pdf.content());
    }
}
