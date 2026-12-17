package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.DocumentSequenceEntity;
import com.novatech.cybertech.entities.enums.DocumentSeries;
import com.novatech.cybertech.repositories.DocumentSequenceRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import jakarta.persistence.PersistenceException;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("DocumentNumberServiceImp — gapless numbers per series and year")
class DocumentNumberServiceImpTest {

    private static final String KEY = "FA-2026";

    @Mock
    private DocumentSequenceRepository repository;
    @Mock
    private EntityManager entityManager;
    @Mock
    private PlatformTransactionManager transactionManager;

    private DocumentNumberServiceImp service;

    @BeforeEach
    void setUp() {
        service = new DocumentNumberServiceImp(repository, entityManager, transactionManager);
    }

    @Test
    @DisplayName("existing series: the locked value is given, formatted on 6 digits, and the counter moves on")
    void existingSeries() {
        final DocumentSequenceEntity sequence = new DocumentSequenceEntity(KEY, 42L);
        when(repository.existsById(KEY)).thenReturn(true);
        when(repository.lockByKey(KEY)).thenReturn(Optional.of(sequence));

        assertThat(service.nextNumber(DocumentSeries.INVOICE, 2026)).isEqualTo("FA-2026-000042");

        assertThat(sequence.getNextValue()).isEqualTo(43L);
        verify(entityManager, never()).persist(any());
    }

    @Test
    @DisplayName("credit notes have their own prefix")
    void creditNoteSeries() {
        when(repository.existsById("AV-2027")).thenReturn(true);
        when(repository.lockByKey("AV-2027")).thenReturn(Optional.of(new DocumentSequenceEntity("AV-2027", 1L)));

        assertThat(service.nextNumber(DocumentSeries.CREDIT_NOTE, 2027)).isEqualTo("AV-2027-000001");
    }

    @Test
    @DisplayName("first number of the year: the counter row is persisted (never merged) in its own transaction, then locked")
    void firstNumberOfTheYear() {
        final DocumentSequenceEntity created = new DocumentSequenceEntity(KEY, 1L);
        when(repository.existsById(KEY)).thenReturn(false);
        when(repository.lockByKey(KEY)).thenReturn(Optional.of(created));
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        assertThat(service.nextNumber(DocumentSeries.INVOICE, 2026)).isEqualTo("FA-2026-000001");

        final ArgumentCaptor<DocumentSequenceEntity> persisted = ArgumentCaptor.forClass(DocumentSequenceEntity.class);
        verify(entityManager).persist(persisted.capture());
        verify(entityManager).flush();
        assertThat(persisted.getValue().getSequenceKey()).isEqualTo(KEY);
        assertThat(persisted.getValue().getNextValue()).isEqualTo(1L);
        final ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(definition.capture());
        assertThat(definition.getValue().getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThat(created.getNextValue()).isEqualTo(2L);
        // Created before any locking read: a FOR UPDATE on the missing key would gap-lock the insert.
        final InOrder inOrder = inOrder(repository, entityManager);
        inOrder.verify(entityManager).persist(any());
        inOrder.verify(repository).lockByKey(KEY);
    }

    @Test
    @DisplayName("row created meanwhile by another transaction: the duplicate is ignored and the existing row is locked")
    void concurrentCreation() {
        final DocumentSequenceEntity createdByOther = new DocumentSequenceEntity(KEY, 3L);
        when(repository.existsById(KEY)).thenReturn(false);
        when(repository.lockByKey(KEY)).thenReturn(Optional.of(createdByOther));
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        doThrow(new PersistenceException("duplicate")).when(entityManager).flush();

        assertThat(service.nextNumber(DocumentSeries.INVOICE, 2026)).isEqualTo("FA-2026-000003");
        assertThat(createdByOther.getNextValue()).isEqualTo(4L);
    }

    @Test
    @DisplayName("row still missing after its creation: IllegalStateException")
    void rowStillMissing() {
        when(repository.existsById(KEY)).thenReturn(false);
        when(repository.lockByKey(KEY)).thenReturn(Optional.empty());
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        assertThatThrownBy(() -> service.nextNumber(DocumentSeries.INVOICE, 2026))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(KEY);
    }
}
