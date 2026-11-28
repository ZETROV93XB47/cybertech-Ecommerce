package com.novatech.cybertech.utils;

import com.novatech.cybertech.entities.enums.ShippingProvider;

import java.util.Locale;
import java.util.UUID;

/**
 * Simulated return labels: {@code RET-<carrier>-<12 random hex chars>}, e.g. {@code RET-DHL-1A2B3C4D5E6F}.
 * Carriers are simulated (see {@code ShippingProviderService#deliver}); the unique constraint on
 * {@code returnRequestTable.returnTrackingNumber} is the last guard against a collision.
 */
public final class ReturnTrackingNumberUtils {

    private static final String PREFIX = "RET-";
    private static final String SEPARATOR = "-";
    private static final int RANDOM_PART_LENGTH = 12;

    private ReturnTrackingNumberUtils() {
    }

    public static String generate(final ShippingProvider carrier) {
        final String random = UUID.randomUUID().toString().replace(SEPARATOR, "").substring(0, RANDOM_PART_LENGTH);
        return PREFIX + carrier.name() + SEPARATOR + random.toUpperCase(Locale.ROOT);
    }
}
