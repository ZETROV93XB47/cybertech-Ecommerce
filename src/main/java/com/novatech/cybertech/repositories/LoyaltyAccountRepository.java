package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.LoyaltyAccountEntity;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface LoyaltyAccountRepository extends CrudBaseRepository<LoyaltyAccountEntity, Long> {

    Optional<LoyaltyAccountEntity> findByUser_Id(Long userId);

    Optional<LoyaltyAccountEntity> findByUser_KeycloakId(String keycloakId);
}
