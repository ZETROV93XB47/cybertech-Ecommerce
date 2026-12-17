package com.novatech.cybertech.mappers.entity;

import com.novatech.cybertech.dto.response.invoice.InvoiceResponseDto;
import com.novatech.cybertech.dto.response.order.VatBreakdownDto;
import com.novatech.cybertech.entities.InvoiceEntity;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring")
public interface InvoiceMapper {

    @Mapping(target = "vatBreakdown", expression = "java(mapVatBreakdown(entity.getVatBreakdown()))")
    @Mapping(target = "pdfAvailable", expression = "java(entity.getPdfKey() != null)")
    InvoiceResponseDto toResponseDto(InvoiceEntity entity);

    default List<VatBreakdownDto> mapVatBreakdown(final List<VatBreakdownLine> vatBreakdown) {
        return VatBreakdownDto.fromAll(vatBreakdown);
    }
}
