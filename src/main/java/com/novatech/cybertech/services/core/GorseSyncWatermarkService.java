package com.novatech.cybertech.services.core;

import com.novatech.cybertech.entities.enums.GorseSyncPhase;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Durable watermark of the incremental Gorse sync: per phase, the {@code updatedAt} of the last
 * row Gorse accepted. Losing it only costs one full resync (Gorse upserts are idempotent).
 */
public interface GorseSyncWatermarkService {

    /** The phase's watermark; empty when none was saved yet (or it is unreadable): full sync. */
    Optional<LocalDateTime> getWatermark(GorseSyncPhase phase);

    void saveWatermark(GorseSyncPhase phase, LocalDateTime watermark);
}
