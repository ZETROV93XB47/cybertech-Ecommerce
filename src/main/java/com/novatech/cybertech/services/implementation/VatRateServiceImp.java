package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.ProductCategorySchemaEntity;
import com.novatech.cybertech.entities.ProductEntity;
import com.novatech.cybertech.repositories.ProductCategorySchemaRepository;
import com.novatech.cybertech.services.core.VatRateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.novatech.cybertech.constants.CyberTechAppConstants.DEFAULT_VAT_RATE;

/**
 * See {@link VatRateService}. Read from the database on every pricing (one query): an admin rate
 * change applies to the next order, with no cache to invalidate.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VatRateServiceImp implements VatRateService {

    private final ProductCategorySchemaRepository productCategorySchemaRepository;

    @Override
    @Transactional(readOnly = true)
    public Map<String, BigDecimal> currentRates(final Collection<ProductEntity> products) {
        final Set<String> categoryKeys = products.stream()
                .map(ProductEntity::getCategory)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (categoryKeys.isEmpty()) {
            return Map.of();
        }
        final Map<String, BigDecimal> rates = productCategorySchemaRepository.findByCategoryKeyIn(categoryKeys).stream()
                .collect(Collectors.toMap(ProductCategorySchemaEntity::getCategoryKey, ProductCategorySchemaEntity::getVatRate));
        categoryKeys.stream()
                .filter(categoryKey -> !rates.containsKey(categoryKey))
                .forEach(categoryKey -> log.warn("No product category row for '{}': priced at the default VAT rate {} %", categoryKey, DEFAULT_VAT_RATE));
        return rates;
    }
}
