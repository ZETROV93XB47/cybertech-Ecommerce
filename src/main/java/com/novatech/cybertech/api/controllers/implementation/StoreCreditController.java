package com.novatech.cybertech.api.controllers.implementation;

import com.novatech.cybertech.api.controllers.spec.StoreCreditControllerApiSpec;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditSummaryResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
import com.novatech.cybertech.services.core.StoreCreditService;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


import static com.novatech.cybertech.constants.CyberTechAppConstants.APP_API_VERSION;
import static com.novatech.cybertech.constants.CyberTechAppConstants.DEFAULT_PAGE_SIZE_STORE_CREDIT_HISTORY;
import static com.novatech.cybertech.constants.CyberTechAppConstants.STORE_CREDIT_CONTROLLER_BASE_PATH;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@RestController
@RequiredArgsConstructor
@RequestMapping(version = APP_API_VERSION, value = STORE_CREDIT_CONTROLLER_BASE_PATH)
public class StoreCreditController implements StoreCreditControllerApiSpec {

    private final StoreCreditService storeCreditService;

    @Override
    @GetMapping(value = "/me", produces = APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('USER') or hasRole('ADMIN')")
    public ResponseEntity<StoreCreditSummaryResponseDto> getMySummary(@AuthenticationPrincipal final Jwt jwt) {
        return ResponseEntity.ok(storeCreditService.getMySummary(jwt.getSubject()));
    }

    @Override
    @GetMapping(value = "/me/history", produces = APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('USER') or hasRole('ADMIN')")
    public ResponseEntity<Page<StoreCreditTransactionResponseDto>> getMyHistory(
            @AuthenticationPrincipal final Jwt jwt,
            @PageableDefault(size = DEFAULT_PAGE_SIZE_STORE_CREDIT_HISTORY, sort = "occurredAt", direction = Sort.Direction.DESC) final Pageable pageable
    ) {
        return ResponseEntity.ok(storeCreditService.getMyHistory(jwt.getSubject(), pageable));
    }
}
