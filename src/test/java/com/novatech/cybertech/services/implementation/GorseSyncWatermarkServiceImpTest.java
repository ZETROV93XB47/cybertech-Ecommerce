package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.enums.GorseSyncPhase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GorseSyncWatermarkServiceImpTest {

    private static final String ITEMS_KEY = "gorseSyncWatermark::items";
    private static final String USERS_KEY = "gorseSyncWatermark::users";
    private static final LocalDateTime WATERMARK = LocalDateTime.of(2026, 11, 30, 10, 15, 42);

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private GorseSyncWatermarkServiceImp service;

    @BeforeEach
    void setUp() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    @DisplayName("no key → empty (full sync)")
    void missingKey_empty() {
        when(valueOperations.get(ITEMS_KEY)).thenReturn(null);

        assertThat(service.getWatermark(GorseSyncPhase.ITEMS)).isEmpty();
    }

    @Test
    @DisplayName("stored ISO value → parsed back, one key per phase")
    void storedValue_parsed() {
        when(valueOperations.get(USERS_KEY)).thenReturn(WATERMARK.toString());

        assertThat(service.getWatermark(GorseSyncPhase.USERS)).contains(WATERMARK);
    }

    @Test
    @DisplayName("corrupt value → empty (full resync) instead of failing the phase forever")
    void corruptValue_empty() {
        when(valueOperations.get(ITEMS_KEY)).thenReturn("not-a-date");

        assertThat(service.getWatermark(GorseSyncPhase.ITEMS)).isEmpty();
    }

    @Test
    @DisplayName("save → ISO-8601 string under the phase key, no TTL")
    void save_writesIsoString() {
        service.saveWatermark(GorseSyncPhase.ITEMS, WATERMARK);

        verify(valueOperations).set(ITEMS_KEY, "2026-11-30T10:15:42");
    }
}
