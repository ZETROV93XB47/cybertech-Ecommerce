package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.enums.ShippingProvider;
import com.novatech.cybertech.services.implementation.DHLShippingProviderService;
import com.novatech.cybertech.services.implementation.FedexShippingProviderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class ReturnTrackingNumberUtilsTest {

    @ParameterizedTest
    @EnumSource(ShippingProvider.class)
    void carrierPrefixThenTwelveUppercaseHexChars(final ShippingProvider carrier) {
        assertThat(ReturnTrackingNumberUtils.generate(carrier)).matches("RET-" + carrier.name() + "-[0-9A-F]{12}");
    }

    @Test
    void numbersDifferFromOneCallToTheNext() {
        final Set<String> numbers = IntStream.range(0, 1_000)
                .mapToObj(i -> ReturnTrackingNumberUtils.generate(ShippingProvider.DHL))
                .collect(Collectors.toSet());
        assertThat(numbers).hasSize(1_000);
    }

    @Test
    void eachCarrierIssuesItsOwnLabels() {
        assertThat(new DHLShippingProviderService().createReturnTrackingNumber()).startsWith("RET-DHL-");
        assertThat(new FedexShippingProviderService().createReturnTrackingNumber()).startsWith("RET-FEDEX-");
    }
}
