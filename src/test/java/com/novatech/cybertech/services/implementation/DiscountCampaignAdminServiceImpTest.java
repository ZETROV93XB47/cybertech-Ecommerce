package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.dto.request.admin.DiscountCampaignCreateRequestDto;
import com.novatech.cybertech.dto.request.admin.DiscountCampaignUpdateRequestDto;
import com.novatech.cybertech.dto.response.admin.DiscountCampaignResponseDto;
import com.novatech.cybertech.entities.DiscountCampaignEntity;
import com.novatech.cybertech.entities.enums.DiscountCalculationType;
import com.novatech.cybertech.exceptions.DiscountCampaignMissingRequiredFieldException;
import com.novatech.cybertech.exceptions.DiscountCampaignAlreadyExistsException;
import com.novatech.cybertech.exceptions.DiscountCampaignNotFoundException;
import com.novatech.cybertech.exceptions.NoStrategyFoundForProcessingTheRequest;
import com.novatech.cybertech.factory.DiscountStrategyFactory;
import com.novatech.cybertech.repositories.DiscountCampaignRepository;
import com.novatech.cybertech.strategy.discount.DiscountStrategy;
import org.springframework.dao.DataIntegrityViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DiscountCampaignAdminServiceImpTest {

    @Mock private DiscountCampaignRepository discountCampaignRepository;
    @Mock private DiscountCampaignServiceImp discountCampaignService;
    @Mock private DiscountStrategyFactory discountStrategyFactory;
    @Mock private DiscountStrategy discountStrategy;

    @InjectMocks
    private DiscountCampaignAdminServiceImp service;

    private DiscountCampaignEntity entity(final String key, final DiscountCalculationType calc, final boolean enabled) {
        return DiscountCampaignEntity.builder()
                .uuid(UUID.randomUUID())
                .discountKey(key)
                .calculationType(calc)
                .enabled(enabled)
                .percentage(new BigDecimal("20.00"))
                .priority(50)
                .build();
    }

    @Test
    @DisplayName("getAll returns every campaign sorted by discountKey")
    void getAllSorted() {
        when(discountCampaignRepository.findAll()).thenReturn(List.of(
                entity("WINTER_SALES", DiscountCalculationType.PERCENTAGE, true),
                entity("BLACK_FRIDAY", DiscountCalculationType.PERCENTAGE, false)));

        final List<DiscountCampaignResponseDto> result = service.getAll();

        assertThat(result).hasSize(2);
        assertThat(result.get(0).discountKey()).isEqualTo("BLACK_FRIDAY");
        assertThat(result.get(1).discountKey()).isEqualTo("WINTER_SALES");
    }

    @Test
    @DisplayName("getByDiscountKey returns the matching campaign")
    void getByDiscountKeyFound() {
        final DiscountCampaignEntity e = entity("BLACK_FRIDAY", DiscountCalculationType.PERCENTAGE, true);
        when(discountCampaignRepository.findByDiscountKey("BLACK_FRIDAY")).thenReturn(Optional.of(e));

        final DiscountCampaignResponseDto result = service.getByDiscountKey("BLACK_FRIDAY");

        assertThat(result.discountKey()).isEqualTo("BLACK_FRIDAY");
        assertThat(result.calculationType()).isEqualTo(DiscountCalculationType.PERCENTAGE);
        assertThat(result.enabled()).isTrue();
    }

    @Test
    @DisplayName("getByDiscountKey throws when missing")
    void getByDiscountKeyMissing() {
        when(discountCampaignRepository.findByDiscountKey("BLACK_FRIDAY")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getByDiscountKey("BLACK_FRIDAY"))
                .isInstanceOf(DiscountCampaignNotFoundException.class)
                .hasMessageContaining("BLACK_FRIDAY");
    }

    @Test
    @DisplayName("create persists a new campaign, defaults enabled to false when unset, and evicts nothing extra")
    void createPersists() {
        when(discountCampaignRepository.existsByDiscountKey("SUMMER_FLASH_SALE")).thenReturn(false);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(discountStrategy);
        when(discountCampaignRepository.save(any(DiscountCampaignEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final DiscountCampaignCreateRequestDto req = new DiscountCampaignCreateRequestDto(
                "SUMMER_FLASH_SALE", DiscountCalculationType.PERCENTAGE, null,
                new BigDecimal("25.00"), null, null, null, null, null, 90, null);

        final DiscountCampaignResponseDto result = service.create(req);

        final ArgumentCaptor<DiscountCampaignEntity> captor = ArgumentCaptor.forClass(DiscountCampaignEntity.class);
        verify(discountCampaignRepository).save(captor.capture());
        assertThat(captor.getValue().getDiscountKey()).isEqualTo("SUMMER_FLASH_SALE");
        assertThat(captor.getValue().isEnabled()).isFalse();
        assertThat(captor.getValue().getPercentage()).isEqualByComparingTo("25.00");
        assertThat(result.discountKey()).isEqualTo("SUMMER_FLASH_SALE");
    }

    @Test
    @DisplayName("create honours an explicit enabled=true")
    void createHonoursEnabledTrue() {
        when(discountCampaignRepository.existsByDiscountKey("SUMMER_FLASH_SALE")).thenReturn(false);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(discountStrategy);
        when(discountCampaignRepository.save(any(DiscountCampaignEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final DiscountCampaignCreateRequestDto req = new DiscountCampaignCreateRequestDto(
                "SUMMER_FLASH_SALE", DiscountCalculationType.PERCENTAGE, true,
                new BigDecimal("25.00"), null, null, null, null, null, 90, null);

        service.create(req);

        final ArgumentCaptor<DiscountCampaignEntity> captor = ArgumentCaptor.forClass(DiscountCampaignEntity.class);
        verify(discountCampaignRepository).save(captor.capture());
        assertThat(captor.getValue().isEnabled()).isTrue();
    }

    @Test
    @DisplayName("create rejects a duplicate discountKey without touching the strategy factory or repository save")
    void createRejectsDuplicate() {
        when(discountCampaignRepository.existsByDiscountKey("BLACK_FRIDAY")).thenReturn(true);

        final DiscountCampaignCreateRequestDto req = new DiscountCampaignCreateRequestDto(
                "BLACK_FRIDAY", DiscountCalculationType.PERCENTAGE, true,
                new BigDecimal("25.00"), null, null, null, null, null, 90, null);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(DiscountCampaignAlreadyExistsException.class)
                .hasMessageContaining("BLACK_FRIDAY");

        verify(discountCampaignRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: a concurrent create winning the race -> unique constraint mapped to DiscountCampaignAlreadyExistsException")
    void createConcurrentDuplicateCaughtByConstraint() {
        when(discountCampaignRepository.existsByDiscountKey("SUMMER_FLASH_SALE")).thenReturn(false);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(discountStrategy);
        when(discountCampaignRepository.save(any(DiscountCampaignEntity.class)))
                .thenThrow(new DataIntegrityViolationException("uk_discount_campaign_key"));

        final DiscountCampaignCreateRequestDto req = new DiscountCampaignCreateRequestDto(
                "SUMMER_FLASH_SALE", DiscountCalculationType.PERCENTAGE, true,
                new BigDecimal("25.00"), null, null, null, null, null, 90, null);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(DiscountCampaignAlreadyExistsException.class)
                .hasMessageContaining("SUMMER_FLASH_SALE");
    }

    @Test
    @DisplayName("create rejects a calculationType with no wired strategy")
    void createRejectsUnwiredCalculationType() {
        when(discountCampaignRepository.existsByDiscountKey("SUMMER_FLASH_SALE")).thenReturn(false);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.FIXED_AMOUNT)).thenReturn(null);

        final DiscountCampaignCreateRequestDto req = new DiscountCampaignCreateRequestDto(
                "SUMMER_FLASH_SALE", DiscountCalculationType.FIXED_AMOUNT, true,
                null, new BigDecimal("10.00"), null, null, null, null, 90, null);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(NoStrategyFoundForProcessingTheRequest.class);

        verify(discountCampaignRepository, never()).save(any());
    }

    @Test
    @DisplayName("create rejects calculationType=PERCENTAGE with no percentage")
    void createRejectsPercentageWithoutPercentage() {
        when(discountCampaignRepository.existsByDiscountKey("SUMMER_FLASH_SALE")).thenReturn(false);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(discountStrategy);

        final DiscountCampaignCreateRequestDto req = new DiscountCampaignCreateRequestDto(
                "SUMMER_FLASH_SALE", DiscountCalculationType.PERCENTAGE, true,
                null, null, null, null, null, null, 90, null);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(DiscountCampaignMissingRequiredFieldException.class);

        verify(discountCampaignRepository, never()).save(any());
    }

    @Test
    @DisplayName("create rejects calculationType=FIXED_AMOUNT with no fixedAmount")
    void createRejectsFixedAmountWithoutFixedAmount() {
        when(discountCampaignRepository.existsByDiscountKey("SUMMER_FLASH_SALE")).thenReturn(false);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.FIXED_AMOUNT)).thenReturn(discountStrategy);

        final DiscountCampaignCreateRequestDto req = new DiscountCampaignCreateRequestDto(
                "SUMMER_FLASH_SALE", DiscountCalculationType.FIXED_AMOUNT, true,
                null, null, null, null, null, null, 90, null);

        assertThatThrownBy(() -> service.create(req))
                .isInstanceOf(DiscountCampaignMissingRequiredFieldException.class);

        verify(discountCampaignRepository, never()).save(any());
    }

    @Test
    @DisplayName("update applies non-null fields, persists, and evicts the cache")
    void updateAppliesAndEvicts() {
        final DiscountCampaignEntity existing = entity("BLACK_FRIDAY", DiscountCalculationType.PERCENTAGE, false);
        when(discountCampaignRepository.findByDiscountKey("BLACK_FRIDAY")).thenReturn(Optional.of(existing));
        when(discountCampaignRepository.save(any(DiscountCampaignEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final LocalDateTime starts = LocalDateTime.now();
        final DiscountCampaignUpdateRequestDto patch = new DiscountCampaignUpdateRequestDto(
                /* enabled */ true,
                /* calculationType */ null,
                /* percentage */ new BigDecimal("35.00"),
                /* fixedAmount */ null,
                /* minOrderAmount */ new BigDecimal("50.00"),
                /* maxDiscountAmount */ new BigDecimal("100.00"),
                /* startsAt */ starts,
                /* endsAt */ null,
                /* priority */ 75, null);

        final DiscountCampaignResponseDto result = service.update("BLACK_FRIDAY", patch);

        final ArgumentCaptor<DiscountCampaignEntity> saveCap = ArgumentCaptor.forClass(DiscountCampaignEntity.class);
        verify(discountCampaignRepository).save(saveCap.capture());
        final DiscountCampaignEntity saved = saveCap.getValue();
        assertThat(saved.isEnabled()).isTrue();
        assertThat(saved.getPercentage()).isEqualByComparingTo("35.00");
        assertThat(saved.getMinOrderAmount()).isEqualByComparingTo("50.00");
        assertThat(saved.getMaxDiscountAmount()).isEqualByComparingTo("100.00");
        assertThat(saved.getStartsAt()).isEqualTo(starts);
        assertThat(saved.getPriority()).isEqualTo(75);
        // calculationType was null in patch — left untouched
        assertThat(saved.getCalculationType()).isEqualTo(DiscountCalculationType.PERCENTAGE);

        verify(discountCampaignService).evictCache("BLACK_FRIDAY");
        assertThat(result.enabled()).isTrue();
        assertThat(result.percentage()).isEqualByComparingTo("35.00");
    }

    @Test
    @DisplayName("create stores maxUsesPerUser and returns it")
    void createStoresMaxUsesPerUser() {
        when(discountCampaignRepository.existsByDiscountKey("WELCOME")).thenReturn(false);
        when(discountStrategyFactory.getStrategy(DiscountCalculationType.PERCENTAGE)).thenReturn(discountStrategy);
        when(discountCampaignRepository.save(any(DiscountCampaignEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final DiscountCampaignResponseDto result = service.create(new DiscountCampaignCreateRequestDto(
                "WELCOME", DiscountCalculationType.PERCENTAGE, true,
                new BigDecimal("10.00"), null, null, null, null, null, null, 1));

        final ArgumentCaptor<DiscountCampaignEntity> captor = ArgumentCaptor.forClass(DiscountCampaignEntity.class);
        verify(discountCampaignRepository).save(captor.capture());
        assertThat(captor.getValue().getMaxUsesPerUser()).isEqualTo(1);
        assertThat(result.maxUsesPerUser()).isEqualTo(1);
    }

    @Test
    @DisplayName("update sets maxUsesPerUser; 0 lifts the limit; null leaves it unchanged")
    void updateMaxUsesPerUser() {
        final DiscountCampaignEntity existing = entity("WELCOME", DiscountCalculationType.PERCENTAGE, true);
        when(discountCampaignRepository.findByDiscountKey("WELCOME")).thenReturn(Optional.of(existing));
        when(discountCampaignRepository.save(any(DiscountCampaignEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        service.update("WELCOME", new DiscountCampaignUpdateRequestDto(null, null, null, null, null, null, null, null, null, 3));
        assertThat(existing.getMaxUsesPerUser()).isEqualTo(3);

        service.update("WELCOME", new DiscountCampaignUpdateRequestDto(null, null, null, null, null, null, null, null, null, null));
        assertThat(existing.getMaxUsesPerUser()).isEqualTo(3);

        final DiscountCampaignResponseDto lifted = service.update("WELCOME",
                new DiscountCampaignUpdateRequestDto(null, null, null, null, null, null, null, null, null, 0));
        assertThat(existing.getMaxUsesPerUser()).isNull();
        assertThat(lifted.maxUsesPerUser()).isNull();
    }

    @Test
    @DisplayName("update with all-null fields leaves the entity unchanged but still evicts the cache")
    void updateWithAllNulls() {
        final DiscountCampaignEntity existing = entity("WINTER_SALES", DiscountCalculationType.PERCENTAGE, true);
        when(discountCampaignRepository.findByDiscountKey("WINTER_SALES")).thenReturn(Optional.of(existing));
        when(discountCampaignRepository.save(any(DiscountCampaignEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        final DiscountCampaignUpdateRequestDto patch = new DiscountCampaignUpdateRequestDto(
                null, null, null, null, null, null, null, null, null, null);

        service.update("WINTER_SALES", patch);

        verify(discountCampaignRepository).save(existing);
        verify(discountCampaignService).evictCache("WINTER_SALES");
    }

    @Test
    @DisplayName("update rejects switching calculationType to PERCENTAGE without supplying percentage in the same call")
    void updateRejectsSwitchingToPercentageWithoutPercentage() {
        final DiscountCampaignEntity existing = DiscountCampaignEntity.builder()
                .uuid(UUID.randomUUID())
                .discountKey("BLACK_FRIDAY")
                .calculationType(DiscountCalculationType.FIXED_AMOUNT)
                .fixedAmount(new BigDecimal("10.00"))
                .enabled(true)
                .priority(50)
                .build();
        when(discountCampaignRepository.findByDiscountKey("BLACK_FRIDAY")).thenReturn(Optional.of(existing));

        final DiscountCampaignUpdateRequestDto patch = new DiscountCampaignUpdateRequestDto(
                null, DiscountCalculationType.PERCENTAGE, null, null, null, null, null, null, null, null);

        assertThatThrownBy(() -> service.update("BLACK_FRIDAY", patch))
                .isInstanceOf(DiscountCampaignMissingRequiredFieldException.class);

        verify(discountCampaignRepository, never()).save(any());
        verify(discountCampaignService, never()).evictCache(any());
    }

    @Test
    @DisplayName("update on missing campaign throws DiscountCampaignNotFoundException without saving")
    void updateMissing() {
        when(discountCampaignRepository.findByDiscountKey("SPRING_SALES")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update("SPRING_SALES",
                new DiscountCampaignUpdateRequestDto(true, null, null, null, null, null, null, null, null, null)))
                .isInstanceOf(DiscountCampaignNotFoundException.class);

        verify(discountCampaignRepository, never()).save(any());
        verify(discountCampaignService, never()).evictCache(any());
    }

    @Test
    @DisplayName("deleteByDiscountKey deletes the campaign and evicts the cache")
    void deleteRemovesAndEvicts() {
        final DiscountCampaignEntity existing = entity("BLACK_FRIDAY", DiscountCalculationType.PERCENTAGE, true);
        when(discountCampaignRepository.findByDiscountKey("BLACK_FRIDAY")).thenReturn(Optional.of(existing));

        service.deleteByDiscountKey("BLACK_FRIDAY");

        verify(discountCampaignRepository).delete(existing);
        verify(discountCampaignService).evictCache("BLACK_FRIDAY");
    }

    @Test
    @DisplayName("deleteByDiscountKey on missing campaign throws without deleting")
    void deleteMissing() {
        when(discountCampaignRepository.findByDiscountKey("BLACK_FRIDAY")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deleteByDiscountKey("BLACK_FRIDAY"))
                .isInstanceOf(DiscountCampaignNotFoundException.class);

        verify(discountCampaignRepository, never()).delete(any());
        verify(discountCampaignService, never()).evictCache(any());
    }
}
