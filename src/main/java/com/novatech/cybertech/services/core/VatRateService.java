package com.novatech.cybertech.services.core;

import com.novatech.cybertech.entities.ProductEntity;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/**
 * Current VAT rate of product categories ({@code ProductCategorySchemaEntity#vatRate}), read when
 * an order is priced: placement, quote and the repriced lines of {@code updateOrder}. The VAT
 * itself is computed by {@code VatCalculationUtils}.
 */
public interface VatRateService {

    /**
     * @param products the products being priced.
     * @return the current VAT rate (percent) per category key of {@code products}. A category with no
     *         row is left out (logged in warn): callers then use
     *         {@code CyberTechAppConstants#DEFAULT_VAT_RATE}, see {@code OrderPricingUtils#vatRateOf}.
     */
    Map<String, BigDecimal> currentRates(Collection<ProductEntity> products);
}
