package com.novatech.cybertech.services.implementation;

import com.novatech.cybertech.entities.DocumentSequenceEntity;
import com.novatech.cybertech.entities.enums.DocumentSeries;
import com.novatech.cybertech.repositories.DocumentSequenceRepository;
import com.novatech.cybertech.services.core.DocumentNumberService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * See {@link DocumentNumberService}. The first number of a year creates its counter row in a
 * separate transaction ({@code REQUIRES_NEW}): two first documents of the year at the same time
 * both try, one insert loses on the primary key and both then lock the same row.
 */
@Slf4j
@Service
public class DocumentNumberServiceImp implements DocumentNumberService {

    private static final long FIRST_VALUE = 1L;
    private static final String NUMBER_FORMAT = "%s-%06d";
    private static final String KEY_FORMAT = "%s-%d";

    private final DocumentSequenceRepository documentSequenceRepository;
    private final EntityManager entityManager;
    private final TransactionTemplate newTransaction;

    public DocumentNumberServiceImp(final DocumentSequenceRepository documentSequenceRepository,
                                    final EntityManager entityManager,
                                    final PlatformTransactionManager transactionManager) {
        this.documentSequenceRepository = documentSequenceRepository;
        this.entityManager = entityManager;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public String nextNumber(final DocumentSeries series, final int year) {
        final String key = KEY_FORMAT.formatted(series.getPrefix(), year);
        // Never lock a missing row: SELECT ... FOR UPDATE on an absent key takes an InnoDB gap lock
        // that the REQUIRES_NEW insert below would then wait on, held by its own caller (lock wait
        // timeout). The plain existence check takes no lock.
        if (!documentSequenceRepository.existsById(key)) {
            create(key);
        }
        final DocumentSequenceEntity sequence = documentSequenceRepository.lockByKey(key)
                .orElseThrow(() -> new IllegalStateException("Numbering series " + key + " could not be created"));
        final long value = sequence.getNextValue();
        sequence.setNextValue(value + 1);
        return NUMBER_FORMAT.formatted(key, value);
    }

    private void create(final String key) {
        try {
            // persist, never save: save() merges an entity with an assigned id, which would reset
            // a row created meanwhile by another transaction back to 1.
            newTransaction.executeWithoutResult(status -> {
                entityManager.persist(new DocumentSequenceEntity(key, FIRST_VALUE));
                entityManager.flush();
            });
            log.info("Numbering series {} started", key);
        } catch (DataIntegrityViolationException | PersistenceException e) {
            // Raw EntityManager: the duplicate key surfaces untranslated (PersistenceException).
            log.debug("Numbering series {} created at the same time by another transaction", key);
        }
    }
}
