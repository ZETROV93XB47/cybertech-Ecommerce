package com.novatech.cybertech.mappers.entity;

import com.novatech.cybertech.dto.response.storecredit.StoreCreditTransactionResponseDto;
import com.novatech.cybertech.entities.StoreCreditTransactionEntity;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface StoreCreditTransactionMapper {

    @Mapping(target = "typeLabel", source = "type.label")
    @Mapping(target = "returnUuid", source = "returnRequest.uuid")
    StoreCreditTransactionResponseDto toResponseDto(StoreCreditTransactionEntity entity);
}
