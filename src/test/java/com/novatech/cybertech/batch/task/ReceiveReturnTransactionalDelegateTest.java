package com.novatech.cybertech.batch.task;

import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.enums.ReturnStatus;
import com.novatech.cybertech.events.ReturnReceivedEvent;
import com.novatech.cybertech.repositories.ReturnRequestRepository;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static java.time.temporal.ChronoUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReceiveReturnTransactionalDelegateTest {

    private static final LocalDateTime CUTOFF = LocalDateTime.now().minusHours(1);

    @Mock private ReturnRequestRepository returnRequestRepository;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private ReceiveReturnTransactionalDelegate delegate;

    @Test
    void approvedBeforeTheCutoff_becomesReceived() {
        final ReturnRequestEntity approved = aReturn(ReturnStatus.APPROVED, CUTOFF.minusMinutes(5));
        when(returnRequestRepository.findById(1L)).thenReturn(Optional.of(approved));

        assertThat(delegate.receive(1L, CUTOFF)).isTrue();

        assertThat(approved.getStatus()).isEqualTo(ReturnStatus.RECEIVED);
        assertThat(approved.getReceivedAt()).isCloseTo(LocalDateTime.now(), within(5, SECONDS));
        verify(returnRequestRepository).saveAndFlush(approved);
        final ArgumentCaptor<ReturnReceivedEvent> event = ArgumentCaptor.forClass(ReturnReceivedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().getReturnEventDto().getReturnUuid()).isEqualTo(approved.getUuid());
        assertThat(event.getValue().getReturnEventDto().getTrackingNumber()).isEqualTo("RET-DHL-ABC");
    }

    @Test
    void approvedExactlyAtTheCutoff_becomesReceived() {
        final ReturnRequestEntity approved = aReturn(ReturnStatus.APPROVED, CUTOFF);
        when(returnRequestRepository.findById(1L)).thenReturn(Optional.of(approved));

        assertThat(delegate.receive(1L, CUTOFF)).isTrue();
        assertThat(approved.getStatus()).isEqualTo(ReturnStatus.RECEIVED);
    }

    @Test
    void approvedAfterTheCutoff_isSkipped() {
        final ReturnRequestEntity approved = aReturn(ReturnStatus.APPROVED, CUTOFF.plusSeconds(1));
        when(returnRequestRepository.findById(1L)).thenReturn(Optional.of(approved));

        assertThat(delegate.receive(1L, CUTOFF)).isFalse();

        assertThat(approved.getStatus()).isEqualTo(ReturnStatus.APPROVED);
        verify(returnRequestRepository, never()).saveAndFlush(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void approvedWithoutApprovalDate_isSkipped() {
        final ReturnRequestEntity approved = aReturn(ReturnStatus.APPROVED, null);
        when(returnRequestRepository.findById(1L)).thenReturn(Optional.of(approved));

        assertThat(delegate.receive(1L, CUTOFF)).isFalse();
        verify(returnRequestRepository, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @EnumSource(value = ReturnStatus.class, names = "APPROVED", mode = EnumSource.Mode.EXCLUDE)
    void notApprovedAnyMore_isSkipped(final ReturnStatus status) {
        final ReturnRequestEntity other = aReturn(status, CUTOFF.minusHours(1));
        when(returnRequestRepository.findById(1L)).thenReturn(Optional.of(other));

        assertThat(delegate.receive(1L, CUTOFF)).isFalse();

        assertThat(other.getStatus()).isEqualTo(status);
        verify(returnRequestRepository, never()).saveAndFlush(any());
    }

    @Test
    void goneInTheMeantime_isSkipped() {
        when(returnRequestRepository.findById(1L)).thenReturn(Optional.empty());

        assertThat(delegate.receive(1L, CUTOFF)).isFalse();
        verify(returnRequestRepository, never()).saveAndFlush(any());
    }

    private static ReturnRequestEntity aReturn(final ReturnStatus status, final LocalDateTime approvedAt) {
        return ReturnRequestEntity.builder().uuid(UUID.randomUUID()).status(status).approvedAt(approvedAt)
                .returnTrackingNumber("RET-DHL-ABC").build();
    }
}
