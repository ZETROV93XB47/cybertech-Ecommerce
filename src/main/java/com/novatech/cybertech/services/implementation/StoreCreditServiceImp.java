package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.response.storecredit.StoreCreditSummaryResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.StoreCreditTransactionEntity;
import com.novatech.cybertech.entities.enums.StoreCreditTransactionType;
import com.novatech.cybertech.mappers.entity.StoreCreditTransactionMapper;
import com.novatech.cybertech.repositories.StoreCreditTransactionRepository;
import com.novatech.cybertech.services.core.StoreCreditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** See {@link StoreCreditService}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoreCreditServiceImp implements StoreCreditService {

    private static final String CURRENCY = "EUR";
    private static final String RETURN_CREDIT_DESCRIPTION = "Retour remboursé en bon d'achat (avoir %s)";

    private final StoreCreditTransactionRepository storeCreditTransactionRepository;
    private final StoreCreditTransactionMapper storeCreditTransactionMapper;

    @Value("${cybertech.store-credit.validity:365d}")
    private Duration validity;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<StoreCreditTransactionEntity> creditForReturn(final ReturnRequestEntity returnRequest) {
        final Optional<StoreCreditTransactionEntity> existing = storeCreditTransactionRepository.findByReturnRequest_Id(returnRequest.getId());
        if (existing.isPresent()) {
            log.info("Return {} already credited as store credit ({})", returnRequest.getUuid(), existing.get().getAmount());
            return existing;
        }
        final BigDecimal amount = Optional.ofNullable(returnRequest.getRefundAmount()).orElse(BigDecimal.ZERO);
        if (amount.signum() <= 0) {
            return Optional.empty();
        }
        final LocalDateTime now = LocalDateTime.now();
        final StoreCreditTransactionEntity lot = storeCreditTransactionRepository.save(StoreCreditTransactionEntity.builder()
                .user(returnRequest.getUser())
                .type(StoreCreditTransactionType.CREDIT)
                .amount(amount)
                .remainingAmount(amount)
                .expiresAt(now.plus(validity))
                .occurredAt(now)
                .returnRequest(returnRequest)
                .description(RETURN_CREDIT_DESCRIPTION.formatted(returnRequest.getCreditNoteNumber()))
                .build());
        log.info("Return {}: {} {} credited as store credit, valid until {}", returnRequest.getUuid(), amount, CURRENCY, lot.getExpiresAt());
        return Optional.of(lot);
    }

    @Override
    @Transactional(readOnly = true)
    public StoreCreditSummaryResponseDto getMySummary(final String keycloakId) {
        final BigDecimal balance = storeCreditTransactionRepository.balanceOf(keycloakId);
        final List<StoreCreditTransactionEntity> lots = storeCreditTransactionRepository.findLiveLots(keycloakId, LocalDateTime.now());
        final Optional<StoreCreditTransactionEntity> next = lots.stream().findFirst();
        return StoreCreditSummaryResponseDto.builder()
                .balance(balance)
                .currency(CURRENCY)
                // Lots expiring the same day are shown together.
                .nextExpiringAmount(next.map(first -> lots.stream()
                        .filter(lot -> lot.getExpiresAt().toLocalDate().equals(first.getExpiresAt().toLocalDate()))
                        .map(StoreCreditTransactionEntity::getRemainingAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)).orElse(null))
                .nextExpiryAt(next.map(StoreCreditTransactionEntity::getExpiresAt).orElse(null))
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<StoreCreditTransactionResponseDto> getMyHistory(final String keycloakId, final Pageable pageable) {
        return storeCreditTransactionRepository.findByUser_KeycloakId(keycloakId, pageable).map(storeCreditTransactionMapper::toResponseDto);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public BigDecimal expireLot(final Long lotId, final LocalDateTime now) {
        final Optional<StoreCreditTransactionEntity> found = storeCreditTransactionRepository.findById(lotId);
        if (found.isEmpty()) {
            return BigDecimal.ZERO;
        }
        final StoreCreditTransactionEntity lot = found.get();
        if (lot.getRemainingAmount() == null || lot.getRemainingAmount().signum() <= 0
                || lot.getExpiresAt() == null || lot.getExpiresAt().isAfter(now)) {
            return BigDecimal.ZERO;
        }
        final BigDecimal expired = lot.getRemainingAmount();
        lot.setRemainingAmount(BigDecimal.ZERO);
        storeCreditTransactionRepository.save(lot);
        storeCreditTransactionRepository.save(StoreCreditTransactionEntity.builder()
                .user(lot.getUser())
                .type(StoreCreditTransactionType.EXPIRE)
                .amount(expired.negate())
                .occurredAt(now)
                .lotId(lot.getId())
                .build());
        log.info("Store credit: {} {} of lot {} expired", expired, CURRENCY, lotId);
        return expired;
    }
}
