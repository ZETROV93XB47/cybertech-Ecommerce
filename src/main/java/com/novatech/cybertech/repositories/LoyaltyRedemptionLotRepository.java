package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.LoyaltyRedemptionLotEntity;
import com.novatech.cybertech.entities.LoyaltyTransactionEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface LoyaltyRedemptionLotRepository extends CrudBaseRepository<LoyaltyRedemptionLotEntity, Long> {

    /** Lots a REDEEM movement took points from, with the lots loaded to give the points back. */
    @EntityGraph(attributePaths = "lot")
    List<LoyaltyRedemptionLotEntity> findByRedemption(LoyaltyTransactionEntity redemption);
}
