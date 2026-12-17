package com.novatech.cybertech.repositories;

import com.novatech.cybertech.entities.ProductCategorySchemaEntity;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ProductCategorySchemaRepository extends CrudBaseRepository<ProductCategorySchemaEntity, Long> {

    Optional<ProductCategorySchemaEntity> findByCategoryKey(String categoryKey);

    List<ProductCategorySchemaEntity> findByActiveTrue();

    boolean existsByCategoryKey(String categoryKey);

    /** Rows of the given categories, active or not (a product keeps its category's VAT rate either way). */
    List<ProductCategorySchemaEntity> findByCategoryKeyIn(Collection<String> categoryKeys);
}
