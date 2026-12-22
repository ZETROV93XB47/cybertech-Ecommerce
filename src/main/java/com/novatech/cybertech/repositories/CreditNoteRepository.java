package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.CreditNoteEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CreditNoteRepository extends JpaRepository<CreditNoteEntity, Long> {

    Optional<CreditNoteEntity> findByUuid(UUID uuid);

    Optional<CreditNoteEntity> findByReturnRequest_Id(Long returnRequestId);

    /** Credit notes of the user with this Keycloak id (the customer of the return). */
    @Query("SELECT c FROM CreditNoteEntity c WHERE c.returnRequest.user.keycloakId = :keycloakId")
    Page<CreditNoteEntity> findByOwnerKeycloakId(@Param("keycloakId") String keycloakId, Pageable pageable);

    /** Uuids of the credit notes issued before {@code issuedBefore} still without PDF, oldest first. */
    @Query("SELECT c.uuid FROM CreditNoteEntity c WHERE c.pdfKey IS NULL AND c.issuedAt < :issuedBefore ORDER BY c.issuedAt")
    List<UUID> findUuidsWithoutPdfIssuedBefore(@Param("issuedBefore") LocalDateTime issuedBefore, Pageable pageable);

    /** Keycloak id of the credit note's customer; empty for an unknown credit note. */
    @Query("SELECT c.returnRequest.user.keycloakId FROM CreditNoteEntity c WHERE c.uuid = :uuid")
    Optional<String> findOwnerKeycloakId(@Param("uuid") UUID uuid);
}
