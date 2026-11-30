package com.novatech.cybertech.dto.data;

import java.util.UUID;

/** A received return waiting for the simulated inspection ({@code AutoInspectReturnsTasklet}). */
public record ReturnInspectionCandidate(UUID returnUuid, UUID orderUuid, String comment) {
}
