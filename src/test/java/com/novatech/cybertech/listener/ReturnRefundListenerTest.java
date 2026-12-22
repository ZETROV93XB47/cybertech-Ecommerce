package com.novatech.cybertech.listener;

import com.novatech.cybertech.dto.data.ReturnEventDto;
import com.novatech.cybertech.events.ReturnAcceptedEvent;
import com.novatech.cybertech.services.core.ReturnRefundService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReturnRefundListenerTest {

    @Mock private ReturnRefundService returnRefundService;

    @InjectMocks
    private ReturnRefundListener listener;

    @Test
    void acceptedReturn_requestsItsRefund() {
        final UUID returnUuid = UUID.randomUUID();

        listener.onReturnAccepted(new ReturnAcceptedEvent(ReturnEventDto.builder().returnUuid(returnUuid).build()));

        verify(returnRefundService).requestRefund(returnUuid);
    }

    @Test
    void refundIsRequestedOnlyAfterTheSettlementCommits() throws NoSuchMethodException {
        final TransactionalEventListener annotation = ReturnRefundListener.class
                .getMethod("onReturnAccepted", ReturnAcceptedEvent.class).getAnnotation(TransactionalEventListener.class);

        assertThat(annotation).isNotNull();
        assertThat(annotation.phase()).isEqualTo(TransactionPhase.AFTER_COMMIT);
    }
}
