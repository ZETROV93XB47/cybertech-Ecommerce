package com.novatech.cybertech.mappers.entity;

import com.novatech.cybertech.dto.response.order.VatBreakdownDto;
import com.novatech.cybertech.dto.response.returns.ReturnItemResponseDto;
import com.novatech.cybertech.dto.response.returns.ReturnRequestResponseDto;
import com.novatech.cybertech.entities.ReturnItemEntity;
import com.novatech.cybertech.entities.ReturnRequestEntity;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring")
public interface ReturnRequestMapper {

    @Mapping(target = "orderUuid", source = "order.uuid")
    @Mapping(target = "statusLabel", source = "status.label")
    @Mapping(target = "reasonLabel", source = "reason.label")
    @Mapping(target = "trackingNumber", source = "returnTrackingNumber")
    @Mapping(target = "refundMethod", expression = "java(com.novatech.cybertech.utils.ReturnRefundUtils.refundMethodOf(entity))")
    @Mapping(target = "vatBreakdown", expression = "java(mapVatBreakdown(entity.getVatBreakdown()))")
    @Mapping(target = "refundedManually", expression = "java(entity.getManualRefundNote() != null)")
    ReturnRequestResponseDto toResponseDto(ReturnRequestEntity entity);

    @Mapping(target = "orderItemUuid", source = "orderItem.uuid")
    @Mapping(target = "productUuid", source = "orderItem.productEntity.uuid")
    @Mapping(target = "productName", source = "orderItem.productEntity.name")
    @Mapping(target = "unitPrice", source = "orderItem.unitPrice")
    ReturnItemResponseDto toItemResponseDto(ReturnItemEntity entity);

    /** The refund's frozen VAT breakdown; {@code null} before the return is accepted. */
    default List<VatBreakdownDto> mapVatBreakdown(final List<VatBreakdownLine> vatBreakdown) {
        return VatBreakdownDto.fromAll(vatBreakdown);
    }
}
