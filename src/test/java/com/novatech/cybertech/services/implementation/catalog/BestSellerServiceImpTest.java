package com.novatech.cybertech.services.implementation.catalog;

import com.novatech.cybertech.dto.data.BestSellerRanking;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.repositories.ProductRepository;
import com.novatech.cybertech.services.core.BestSellerRankingService;
import com.novatech.cybertech.services.implementation.BestSellerServiceImp;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;

import static com.novatech.cybertech.constants.CyberTechAppConstants.SOLD_ORDER_STATUSES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BestSellerServiceImpTest {

    @Mock
    private BestSellerRankingService bestSellerRankingService;

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private BestSellerServiceImp service;

    private static ProductEntity product(final long id) {
        return ProductEntityBuilder.aValidProductBuilder().id(id).build();
    }

    @Test
    @DisplayName("page inside the cached ranking → products read by id, in ranking order, total from the ranking; no ranking query")
    void pageInsideRanking_servedFromCache() {
        when(bestSellerRankingService.getTopRanking()).thenReturn(new BestSellerRanking(List.of(30L, 10L, 20L, 40L), 50));
        // findAllById returns rows in any order.
        when(productRepository.findAllById(List.of(20L, 40L))).thenReturn(List.of(product(40L), product(20L)));

        final Page<ProductEntity> page = service.getBestSellers(PageRequest.of(1, 2));

        assertThat(page.getContent()).extracting(ProductEntity::getId).containsExactly(20L, 40L);
        assertThat(page.getTotalElements()).isEqualTo(50);
        assertThat(page.getNumber()).isEqualTo(1);
        verify(productRepository, never()).findBestSellerIds(any(), any());
    }

    @Test
    @DisplayName("a product deleted since the ranking was cached is skipped")
    void deletedProductSkipped() {
        when(bestSellerRankingService.getTopRanking()).thenReturn(new BestSellerRanking(List.of(1L, 2L), 2));
        when(productRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(product(2L)));

        assertThat(service.getTopBestSellers(2)).extracting(ProductEntity::getId).containsExactly(2L);
    }

    @Test
    @DisplayName("ranking holds every product → a larger page is served from it, no ranking query")
    void rankingHoldsEveryProduct_servedFromCache() {
        when(bestSellerRankingService.getTopRanking()).thenReturn(new BestSellerRanking(List.of(1L, 2L, 3L), 3));
        when(productRepository.findAllById(List.of(1L, 2L, 3L))).thenReturn(List.of(product(3L), product(1L), product(2L)));

        assertThat(service.getTopBestSellers(10)).extracting(ProductEntity::getId).containsExactly(1L, 2L, 3L);
        verify(productRepository, never()).findBestSellerIds(any(), any());
    }

    @Test
    @DisplayName("ranking holds every product → a page entirely past its end is empty")
    void rankingHoldsEveryProduct_pastTheEndEmpty() {
        when(bestSellerRankingService.getTopRanking()).thenReturn(new BestSellerRanking(List.of(1L, 2L, 3L), 3));

        final Page<ProductEntity> page = service.getBestSellers(PageRequest.of(5, 10));

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isEqualTo(3);
        verifyNoInteractions(productRepository);
    }

    @Test
    @DisplayName("page past a partial ranking → ranked by the database (sold statuses), total from the count query")
    void pagePastRanking_fallsBackToDatabase() {
        when(bestSellerRankingService.getTopRanking()).thenReturn(new BestSellerRanking(List.of(1L, 2L), 500));
        when(productRepository.findBestSellerIds(SOLD_ORDER_STATUSES, PageRequest.of(3, 2)))
                .thenReturn(new PageImpl<>(List.of(7L, 8L), PageRequest.of(3, 2), 500));
        when(productRepository.findAllById(List.of(7L, 8L))).thenReturn(List.of(product(8L), product(7L)));

        final Page<ProductEntity> page = service.getBestSellers(PageRequest.of(3, 2));

        assertThat(page.getContent()).extracting(ProductEntity::getId).containsExactly(7L, 8L);
        assertThat(page.getTotalElements()).isEqualTo(500);
    }

    @Test
    @DisplayName("empty catalog → empty page, products never read")
    void emptyCatalog() {
        when(bestSellerRankingService.getTopRanking()).thenReturn(new BestSellerRanking(List.of(), 0));

        assertThat(service.getTopBestSellers(5)).isEmpty();
        verifyNoInteractions(productRepository);
    }
}
