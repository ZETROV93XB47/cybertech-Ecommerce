package com.novatech.cybertech.api.controllers.implementation;

import com.novatech.cybertech.api.controllers.spec.InvoiceAdminControllerApiSpec;
import com.novatech.cybertech.dto.response.invoice.InvoiceResponseDto;
import com.novatech.cybertech.services.core.InvoiceService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

import static com.novatech.cybertech.constants.CyberTechAppConstants.APP_API_VERSION;
import static com.novatech.cybertech.constants.CyberTechAppConstants.DEFAULT_PAGE_SIZE_ADMIN;
import static com.novatech.cybertech.constants.CyberTechAppConstants.INVOICES_DEFAULT_SORT_FIELD;
import static com.novatech.cybertech.constants.CyberTechAppConstants.INVOICE_ADMIN_CONTROLLER_BASE_PATH;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

/** Back-office list of the invoices. */
@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@RequestMapping(version = APP_API_VERSION, value = INVOICE_ADMIN_CONTROLLER_BASE_PATH)
public class InvoiceAdminController implements InvoiceAdminControllerApiSpec {

    private final InvoiceService invoiceService;

    @Override
    @GetMapping(produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<Page<InvoiceResponseDto>> getAll(
            @RequestParam(value = "from", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate from,
            @RequestParam(value = "to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) final LocalDate to,
            @PageableDefault(size = DEFAULT_PAGE_SIZE_ADMIN, sort = INVOICES_DEFAULT_SORT_FIELD, direction = Sort.Direction.DESC) final Pageable pageable) {
        return ResponseEntity.ok(invoiceService.findAll(from, to, pageable));
    }
}
