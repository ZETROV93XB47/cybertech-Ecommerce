package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.LoyaltyTierEntity;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface LoyaltyTierRepository extends CrudBaseRepository<LoyaltyTierEntity, Long> {

    Optional<LoyaltyTierEntity> findByTierKey(String tierKey);

    List<LoyaltyTierEntity> findByActiveTrueOrderByRequiredPointsAsc();
}
