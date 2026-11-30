package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.enums.GorseSyncPhase;
import com.novatech.cybertech.services.core.GorseSyncWatermarkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * Stores the watermarks in Redis ({@code gorseSyncWatermark::items}, {@code ::users}), ISO-8601
 * {@link LocalDateTime} strings without TTL, through the same {@link StringRedisTemplate} as
 * {@code ProductCategorySchemaServiceImp}. Redis rather than a table: no schema change, and losing
 * the value (flush, new instance) only triggers one full resync.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GorseSyncWatermarkServiceImp implements GorseSyncWatermarkService {

    private static final String WATERMARK_KEY_PREFIX = "gorseSyncWatermark::";

    private final StringRedisTemplate stringRedisTemplate;

    @Override
    public Optional<LocalDateTime> getWatermark(final GorseSyncPhase phase) {
        final String value = stringRedisTemplate.opsForValue().get(key(phase));
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDateTime.parse(value));
        } catch (DateTimeParseException e) {
            // A corrupt value must not block the phase forever: full resync, then a valid value.
            log.warn("Unreadable Gorse sync watermark {} = '{}' — full resync", key(phase), value);
            return Optional.empty();
        }
    }

    @Override
    public void saveWatermark(final GorseSyncPhase phase, final LocalDateTime watermark) {
        stringRedisTemplate.opsForValue().set(key(phase), watermark.toString());
    }

    private static String key(final GorseSyncPhase phase) {
        return WATERMARK_KEY_PREFIX + phase.getKey();
    }
}
