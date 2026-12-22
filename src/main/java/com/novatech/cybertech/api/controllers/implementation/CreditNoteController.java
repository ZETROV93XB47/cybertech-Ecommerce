package com.novatech.cybertech.api.controllers.implementation;

import com.novatech.cybertech.api.controllers.spec.CreditNoteControllerApiSpec;
import com.novatech.cybertech.dto.response.creditnote.CreditNoteResponseDto;
import com.novatech.cybertech.services.core.CreditNoteService;
import com.novatech.cybertech.utils.ControllerSecurityUtils;
import com.novatech.cybertech.utils.PdfResponseUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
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
import static com.novatech.cybertech.constants.CyberTechAppConstants.CREDIT_NOTE_CONTROLLER_BASE_PATH;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;
import static org.springframework.http.MediaType.APPLICATION_PDF_VALUE;

/** Credit notes (accepted returns) of the connected user. Every rule lives in {@link CreditNoteService}. */
@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('USER') or hasRole('ADMIN')")
@RequestMapping(version = APP_API_VERSION, value = CREDIT_NOTE_CONTROLLER_BASE_PATH)
public class CreditNoteController implements CreditNoteControllerApiSpec {

    private final CreditNoteService creditNoteService;

    @Override
    @GetMapping(value = "/mine", produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<Page<CreditNoteResponseDto>> getMine(
            @AuthenticationPrincipal final Jwt jwt,
            @PageableDefault(size = DEFAULT_PAGE_SIZE_INVOICES, sort = INVOICES_DEFAULT_SORT_FIELD, direction = Sort.Direction.DESC) final Pageable pageable) {
        return ResponseEntity.ok(creditNoteService.findMine(jwt.getSubject(), pageable));
    }

    @Override
    @GetMapping(value = "/{uuid}/pdf", produces = APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> getPdf(@PathVariable("uuid") final UUID uuid, @AuthenticationPrincipal final Jwt jwt) {
        return PdfResponseUtils.attachment(creditNoteService.getPdf(uuid, jwt.getSubject(), ControllerSecurityUtils.isCurrentCallerAdmin()));
    }
}
