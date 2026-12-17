package com.novatech.cybertech.dto.data;

/** Units of one order line already in returns that still count (not rejected). */
public record ReturnedQuantity(Long orderItemId, Long quantity) {
}
