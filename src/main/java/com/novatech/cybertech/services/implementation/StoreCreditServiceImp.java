package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.response.storecredit.StoreCreditSummaryResponseDto;
import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
import com.novatech.cybertech.entities.OrderEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.StoreCreditTransactionEntity;
import com.novatech.cybertech.entities.enums.StoreCreditTransactionType;
import com.novatech.cybertech.mappers.entity.StoreCreditTransactionMapper;
import com.novatech.cybertech.repositories.StoreCreditTransactionRepository;
import com.novatech.cybertech.services.core.StoreCreditService;
import com.novatech.cybertech.utils.OrderPaymentUtils;
import com.novatech.cybertech.utils.ReturnRefundUtils;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/** See {@link StoreCreditService}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoreCreditServiceImp implements StoreCreditService {

    private static final String CURRENCY = "EUR";
    private static final String RETURN_CREDIT_DESCRIPTION = "Retour remboursé en bon d'achat (avoir %s)";
    private static final String USE_DESCRIPTION = "Utilisé sur la commande %s";
    private static final String RESTORE_DESCRIPTION = "Rendu de la commande %s";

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
        // The part given back to the order's own store credit (lot C2b) is not credited again.
        final BigDecimal amount = ReturnRefundUtils.cardPartOf(returnRequest);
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
    public BigDecimal availableBalance(final String keycloakId) {
        return storeCreditTransactionRepository.findLiveLots(keycloakId, LocalDateTime.now()).stream()
                .map(StoreCreditTransactionEntity::getRemainingAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public BigDecimal spendOnOrder(final OrderEntity order, final BigDecimal max) {
        if (max == null || max.signum() <= 0 || order.getUserEntity() == null) {
            return BigDecimal.ZERO;
        }
        final LocalDateTime now = LocalDateTime.now();
        final List<StoreCreditTransactionEntity> lots = storeCreditTransactionRepository.lockLiveLots(order.getUserEntity().getKeycloakId(), now);
        // Stateful allocation (what is left to take shrinks per lot): a plain loop reads clearer.
        final List<StoreCreditTransactionEntity> uses = new ArrayList<>();
        BigDecimal left = max;
        for (final StoreCreditTransactionEntity lot : lots) {
            if (left.signum() <= 0) {
                break;
            }
            final BigDecimal taken = lot.getRemainingAmount().min(left);
            lot.setRemainingAmount(lot.getRemainingAmount().subtract(taken));
            uses.add(movement(lot, order, StoreCreditTransactionType.USE, taken.negate(), now, USE_DESCRIPTION));
            left = left.subtract(taken);
        }
        final BigDecimal spent = max.subtract(left);
        if (spent.signum() == 0) {
            return BigDecimal.ZERO;
        }
        storeCreditTransactionRepository.saveAll(lots);
        storeCreditTransactionRepository.saveAll(uses);
        order.setStoreCreditAmount(OrderPaymentUtils.storeCreditOf(order).add(spent));
        log.info("Store credit: {} {} spent on order {} from {} lot(s)", spent, CURRENCY, order.getUuid(), uses.size());
        return spent;
    }

    @Override
    @Transactional
    public BigDecimal restoreForOrder(final OrderEntity order, final BigDecimal amount) {
        if (order.getId() == null || amount == null || amount.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        // Per lot: what the order still holds of it (its USE minus its RESTORE).
        final Map<Long, BigDecimal> heldByLot = storeCreditTransactionRepository.findOrderMovements(order.getId()).stream()
                .collect(Collectors.groupingBy(StoreCreditTransactionEntity::getLotId,
                        Collectors.reducing(BigDecimal.ZERO, movement -> movement.getAmount().negate(), BigDecimal::add)));
        final List<StoreCreditTransactionEntity> lots = heldByLot.entrySet().stream()
                .filter(held -> held.getValue().signum() > 0)
                .map(held -> storeCreditTransactionRepository.lockById(held.getKey()).orElse(null))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(StoreCreditTransactionEntity::getExpiresAt).reversed())
                .toList();
        final LocalDateTime now = LocalDateTime.now();
        final List<StoreCreditTransactionEntity> restores = new ArrayList<>();
        BigDecimal left = amount;
        for (final StoreCreditTransactionEntity lot : lots) {
            if (left.signum() <= 0) {
                break;
            }
            final BigDecimal back = heldByLot.get(lot.getId()).min(left);
            lot.setRemainingAmount(lot.getRemainingAmount().add(back));
            restores.add(movement(lot, order, StoreCreditTransactionType.RESTORE, back, now, RESTORE_DESCRIPTION));
            left = left.subtract(back);
        }
        final BigDecimal restored = amount.subtract(left);
        if (restored.signum() == 0) {
            return BigDecimal.ZERO;
        }
        storeCreditTransactionRepository.saveAll(lots);
        storeCreditTransactionRepository.saveAll(restores);
        order.setStoreCreditAmount(OrderPaymentUtils.storeCreditOf(order).subtract(restored).max(BigDecimal.ZERO));
        log.info("Store credit: {} {} of order {} ({}) given back to {} lot(s)", restored, CURRENCY, order.getUuid(), order.getStatus(), restores.size());
        return restored;
    }

    @Override
    @Transactional
    public BigDecimal restoreAllForOrder(final OrderEntity order) {
        return restoreForOrder(order, OrderPaymentUtils.storeCreditOf(order));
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
        // Locked: a spend running at the same time either sees the lot expired or spends it first.
        final Optional<StoreCreditTransactionEntity> found = storeCreditTransactionRepository.lockById(lotId);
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

    private static StoreCreditTransactionEntity movement(final StoreCreditTransactionEntity lot, final OrderEntity order,
                                                         final StoreCreditTransactionType type, final BigDecimal amount,
                                                         final LocalDateTime now, final String description) {
        return StoreCreditTransactionEntity.builder()
                .user(lot.getUser())
                .type(type)
                .amount(amount)
                .occurredAt(now)
                .order(order)
                .lotId(lot.getId())
                .description(description.formatted(order.getUuid()))
                .build();
    }
}
