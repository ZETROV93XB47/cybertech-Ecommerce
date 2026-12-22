package com.novatech.cybertech.api.controllers.implementation;

import com.novatech.cybertech.api.controllers.spec.LoyaltyControllerApiSpec;
import com.novatech.cybertech.dto.response.loyalty.LoyaltySummaryResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTierResponseDto;
import com.novatech.cybertech.dto.response.loyalty.LoyaltyTransactionResponseDto;
import com.novatech.cybertech.services.core.LoyaltyService;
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

import java.util.List;

import static com.novatech.cybertech.constants.CyberTechAppConstants.APP_API_VERSION;
import static com.novatech.cybertech.constants.CyberTechAppConstants.DEFAULT_PAGE_SIZE_LOYALTY_HISTORY;
import static com.novatech.cybertech.constants.CyberTechAppConstants.LOYALTY_CONTROLLER_BASE_PATH;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@RestController
@RequiredArgsConstructor
@RequestMapping(version = APP_API_VERSION, value = LOYALTY_CONTROLLER_BASE_PATH)
public class LoyaltyController implements LoyaltyControllerApiSpec {

    private final LoyaltyService loyaltyService;

    @Override
    @GetMapping(value = "/me", produces = APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<LoyaltySummaryResponseDto> getMySummary(@AuthenticationPrincipal final Jwt jwt) {
        return ResponseEntity.ok(loyaltyService.getMySummary(jwt.getSubject()));
    }

    @Override
    @GetMapping(value = "/me/history", produces = APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Page<LoyaltyTransactionResponseDto>> getMyHistory(
            @AuthenticationPrincipal final Jwt jwt,
            @PageableDefault(size = DEFAULT_PAGE_SIZE_LOYALTY_HISTORY, sort = "occurredAt", direction = Sort.Direction.DESC) final Pageable pageable
    ) {
        return ResponseEntity.ok(loyaltyService.getMyHistory(jwt.getSubject(), pageable));
    }

    @Override
    @GetMapping(value = "/tiers", produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<List<LoyaltyTierResponseDto>> getTiers() {
        return ResponseEntity.ok(loyaltyService.getTiers());
    }
}
