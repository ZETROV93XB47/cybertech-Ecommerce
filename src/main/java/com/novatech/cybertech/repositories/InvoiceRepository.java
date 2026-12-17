package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.InvoiceEntity;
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
public interface InvoiceRepository extends JpaRepository<InvoiceEntity, Long> {

    Optional<InvoiceEntity> findByUuid(UUID uuid);

    boolean existsByOrder_Id(Long orderId);

    Optional<InvoiceEntity> findByOrder_Id(Long orderId);

    /** Invoices of the user with this Keycloak id. */
    @Query("SELECT i FROM InvoiceEntity i WHERE i.order.userEntity.keycloakId = :keycloakId")
    Page<InvoiceEntity> findByOwnerKeycloakId(@Param("keycloakId") String keycloakId, Pageable pageable);

    /** Invoices issued in {@code [from, to)}. */
    Page<InvoiceEntity> findByIssuedAtGreaterThanEqualAndIssuedAtLessThan(LocalDateTime from, LocalDateTime to, Pageable pageable);

    /** Uuids of the invoices issued before {@code issuedBefore} still without PDF, oldest first. */
    @Query("SELECT i.uuid FROM InvoiceEntity i WHERE i.pdfKey IS NULL AND i.issuedAt < :issuedBefore ORDER BY i.issuedAt")
    List<UUID> findUuidsWithoutPdfIssuedBefore(@Param("issuedBefore") LocalDateTime issuedBefore, Pageable pageable);

    /** Number of the invoice of the order with this uuid; empty when the order has none. */
    @Query("SELECT i.number FROM InvoiceEntity i WHERE i.orderUuid = :orderUuid")
    Optional<String> findNumberByOrderUuid(@Param("orderUuid") UUID orderUuid);

    /** Keycloak id of the invoice's customer; empty for an unknown invoice. */
    @Query("SELECT i.order.userEntity.keycloakId FROM InvoiceEntity i WHERE i.uuid = :uuid")
    Optional<String> findOwnerKeycloakId(@Param("uuid") UUID uuid);
}
