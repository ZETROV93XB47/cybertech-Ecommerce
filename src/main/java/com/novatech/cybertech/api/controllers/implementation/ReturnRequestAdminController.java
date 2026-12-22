package com.novatech.cybertech.api.controllers.implementation;

import com.novatech.cybertech.api.controllers.spec.ReturnRequestAdminControllerApiSpec;
import com.novatech.cybertech.dto.request.returns.ReturnInspectionRequestDto;
import com.novatech.cybertech.dto.request.returns.ReturnManualRefundRequestDto;
import com.novatech.cybertech.dto.response.returns.ReturnRefundFailureResponseDto;
import com.novatech.cybertech.services.core.ReturnRefundAdminService;
import com.novatech.cybertech.dto.request.returns.ReturnRejectionRequestDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.services.core.ReturnRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.APP_API_VERSION;
import static com.novatech.cybertech.constants.CyberTechAppConstants.DEFAULT_PAGE_SIZE_ADMIN;
import static com.novatech.cybertech.constants.CyberTechAppConstants.RETURNS_DEFAULT_SORT_FIELD;
import static com.novatech.cybertech.constants.CyberTechAppConstants.RETURN_REFUND_FAILURES_SORT_FIELD;
import static com.novatech.cybertech.constants.CyberTechAppConstants.RETURN_REQUEST_ADMIN_CONTROLLER_BASE_PATH;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

/** Admin back-office of the product returns (same shape as {@link OrderManagementAdminController}). */
@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@RequestMapping(version = APP_API_VERSION, value = RETURN_REQUEST_ADMIN_CONTROLLER_BASE_PATH)
public class ReturnRequestAdminController implements ReturnRequestAdminControllerApiSpec {

    private final ReturnRequestService returnRequestService;
    private final ReturnRefundAdminService returnRefundAdminService;

    @Override
    @GetMapping(produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<Page<ReturnRequestResponseDto>> getAll(
            @RequestParam(value = "status", required = false) final Set<ReturnStatus> status,
            @PageableDefault(size = DEFAULT_PAGE_SIZE_ADMIN, sort = RETURNS_DEFAULT_SORT_FIELD, direction = Sort.Direction.DESC) final Pageable pageable) {
        return ResponseEntity.ok(returnRequestService.findAll(status, pageable));
    }

    @Override
    @PostMapping(value = "/{uuid}/approve", produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<ReturnRequestResponseDto> approve(@PathVariable("uuid") final UUID uuid) {
        return ResponseEntity.ok(returnRequestService.approve(uuid));
    }

    @Override
    @PostMapping(value = "/{uuid}/reject", consumes = APPLICATION_JSON_VALUE, produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<ReturnRequestResponseDto> reject(@PathVariable("uuid") final UUID uuid,
                                                           @Valid @RequestBody final ReturnRejectionRequestDto request) {
        return ResponseEntity.ok(returnRequestService.reject(uuid, request.getReason()));
    }

    @Override
    @PostMapping(value = "/{uuid}/inspect", consumes = APPLICATION_JSON_VALUE, produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<ReturnRequestResponseDto> inspect(@PathVariable("uuid") final UUID uuid,
                                                            @Valid @RequestBody final ReturnInspectionRequestDto request) {
        return ResponseEntity.ok(returnRequestService.inspect(uuid, request.getDecision(), request.getRefusalReason()));
    }

    @Override
    @GetMapping(value = "/refund-failures", produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<Page<ReturnRefundFailureResponseDto>> getRefundFailures(
            @PageableDefault(size = DEFAULT_PAGE_SIZE_ADMIN, sort = RETURN_REFUND_FAILURES_SORT_FIELD, direction = Sort.Direction.ASC) final Pageable pageable) {
        return ResponseEntity.ok(returnRefundAdminService.findRefundFailures(pageable));
    }

    @Override
    @PostMapping(value = "/{uuid}/retry-refund", produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<ReturnRequestResponseDto> retryRefund(@PathVariable("uuid") final UUID uuid) {
        return ResponseEntity.ok(returnRefundAdminService.retryRefund(uuid));
    }

    @Override
    @PostMapping(value = "/{uuid}/refunded-manually", consumes = APPLICATION_JSON_VALUE, produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<ReturnRequestResponseDto> markRefundedManually(@PathVariable("uuid") final UUID uuid,
                                                                         @Valid @RequestBody final ReturnManualRefundRequestDto request) {
        return ResponseEntity.ok(returnRefundAdminService.markRefundedManually(uuid, request.getNote()));
    }
}
