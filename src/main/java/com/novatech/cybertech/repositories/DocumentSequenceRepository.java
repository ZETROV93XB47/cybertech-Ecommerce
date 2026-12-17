package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.DocumentSequenceEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface DocumentSequenceRepository extends JpaRepository<DocumentSequenceEntity, String> {

    /** The counter row, locked ({@code SELECT ... FOR UPDATE}) until the caller's transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM DocumentSequenceEntity s WHERE s.sequenceKey = :key")
    Optional<DocumentSequenceEntity> lockByKey(@Param("key") String key);
}
