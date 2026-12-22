package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.ProductCategorySchemaEntity;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.fixtures.builders.ProductEntityBuilder;
import com.novatech.cybertech.repositories.ProductCategorySchemaRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VatRateServiceImpTest {

    @Mock
    private ProductCategorySchemaRepository productCategorySchemaRepository;

    @InjectMocks
    private VatRateServiceImp service;

    private static ProductEntity product(final String category) {
        return ProductEntityBuilder.aValidProductBuilder().category(category).build();
    }

    private static ProductCategorySchemaEntity category(final String categoryKey, final String vatRate, final boolean active) {
        return ProductCategorySchemaEntity.builder().categoryKey(categoryKey).label(categoryKey).jsonSchema("{}")
                .active(active).vatRate(new BigDecimal(vatRate)).build();
    }

    @Test
    @DisplayName("one query for the distinct categories; inactive categories keep their rate; unknown ones are left out")
    void ratesPerCategory() {
        when(productCategorySchemaRepository.findByCategoryKeyIn(Set.of("COMPUTER", "BOOK", "GHOST")))
                .thenReturn(List.of(category("COMPUTER", "20.00", true), category("BOOK", "5.50", false)));

        final Map<String, BigDecimal> rates = service.currentRates(
                List.of(product("COMPUTER"), product("BOOK"), product("COMPUTER"), product("GHOST"), product(null)));

        assertThat(rates).containsOnlyKeys("COMPUTER", "BOOK");
        assertThat(rates.get("COMPUTER")).isEqualByComparingTo("20.00");
        assertThat(rates.get("BOOK")).isEqualByComparingTo("5.50");
        verify(productCategorySchemaRepository).findByCategoryKeyIn(Set.of("COMPUTER", "BOOK", "GHOST"));
    }

    @Test
    @DisplayName("no category to look up: no query")
    void noCategory() {
        assertThat(service.currentRates(List.of(product(null)))).isEmpty();
        verifyNoInteractions(productCategorySchemaRepository);
    }

    @Test
    @DisplayName("a category built without a rate is at the default 20 %")
    void entityDefault() {
        assertThat(ProductCategorySchemaEntity.builder().categoryKey("X").build().getVatRate()).isEqualByComparingTo("20.00");
        assertThat(new ProductCategorySchemaEntity().getVatRate()).isEqualByComparingTo("20.00");
    }
}
