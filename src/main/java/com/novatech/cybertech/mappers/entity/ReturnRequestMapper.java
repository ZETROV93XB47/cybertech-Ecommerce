package com.novatech.cybertech.mappers.entity;

import com.novatech.cybertech.dto.response.returns.ReturnItemResponseDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.ReturnItemEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface ReturnRequestMapper {

    @Mapping(target = "orderUuid", source = "order.uuid")
    @Mapping(target = "statusLabel", source = "status.label")
    @Mapping(target = "reasonLabel", source = "reason.label")
    @Mapping(target = "trackingNumber", source = "returnTrackingNumber")
    ReturnRequestResponseDto toResponseDto(ReturnRequestEntity entity);

    @Mapping(target = "orderItemUuid", source = "orderItem.uuid")
    @Mapping(target = "productUuid", source = "orderItem.productEntity.uuid")
    @Mapping(target = "productName", source = "orderItem.productEntity.name")
    @Mapping(target = "unitPrice", source = "orderItem.unitPrice")
    ReturnItemResponseDto toItemResponseDto(ReturnItemEntity entity);
}
