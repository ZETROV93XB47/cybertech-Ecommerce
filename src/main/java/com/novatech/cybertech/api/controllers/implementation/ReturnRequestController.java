package com.novatech.cybertech.api.controllers.implementation;

import com.novatech.cybertech.api.controllers.spec.ReturnRequestControllerApiSpec;
import com.novatech.cybertech.dto.request.returns.ReturnRequestCreateDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.services.core.ReturnRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.novatech.cybertech.constants.CyberTechAppConstants.APP_API_VERSION;
import static com.novatech.cybertech.constants.CyberTechAppConstants.DEFAULT_PAGE_SIZE_RETURNS;
import static com.novatech.cybertech.constants.CyberTechAppConstants.RETURNS_DEFAULT_SORT_FIELD;
import static com.novatech.cybertech.constants.CyberTechAppConstants.RETURN_REQUEST_CONTROLLER_BASE_PATH;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

/** Product returns of the connected user. Every rule lives in {@link ReturnRequestService}. */
@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('USER') or hasRole('ADMIN')")
@RequestMapping(version = APP_API_VERSION, value = RETURN_REQUEST_CONTROLLER_BASE_PATH)
public class ReturnRequestController implements ReturnRequestControllerApiSpec {

    private final ReturnRequestService returnRequestService;

    @Override
    @PostMapping(consumes = APPLICATION_JSON_VALUE, produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<ReturnRequestResponseDto> requestReturn(@Valid @RequestBody final ReturnRequestCreateDto request,
                                                                  @AuthenticationPrincipal final Jwt jwt) {
        return ResponseEntity.status(HttpStatus.CREATED).body(returnRequestService.requestReturn(jwt.getSubject(), request));
    }

    @Override
    @GetMapping(value = "/mine", produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<Page<ReturnRequestResponseDto>> getMine(
            @AuthenticationPrincipal final Jwt jwt,
            @PageableDefault(size = DEFAULT_PAGE_SIZE_RETURNS, sort = RETURNS_DEFAULT_SORT_FIELD, direction = Sort.Direction.DESC) final Pageable pageable) {
        return ResponseEntity.ok(returnRequestService.findMine(jwt.getSubject(), pageable));
    }

    @Override
    @GetMapping(value = "/{uuid}", produces = APPLICATION_JSON_VALUE)
    public ResponseEntity<ReturnRequestResponseDto> getMineByUuid(@PathVariable("uuid") final UUID uuid,
                                                                  @AuthenticationPrincipal final Jwt jwt) {
        return ResponseEntity.ok(returnRequestService.getMine(jwt.getSubject(), uuid));
    }
}
