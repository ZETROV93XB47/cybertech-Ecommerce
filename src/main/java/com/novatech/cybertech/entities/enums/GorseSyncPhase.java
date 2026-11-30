package com.novatech.cybertech.entities.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Incremental phases of {@code GorseSyncTasklet}: each one keeps its own watermark (see
 * {@code GorseSyncWatermarkService}). The feedback phase is not listed: it uses a sliding
 * lookback window, not a watermark.
 */
@Getter
@RequiredArgsConstructor
public enum GorseSyncPhase {
    ITEMS("items"),
    USERS("users");

    /** Suffix of the phase's watermark key. */
    private final String key;
}
