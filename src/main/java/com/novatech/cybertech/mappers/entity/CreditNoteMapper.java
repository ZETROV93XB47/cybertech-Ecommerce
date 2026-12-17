package com.novatech.cybertech.mappers.entity;

import com.novatech.cybertech.dto.response.creditnote.CreditNoteResponseDto;
import com.novatech.cybertech.dto.response.order.VatBreakdownDto;
import com.novatech.cybertech.entities.CreditNoteEntity;
import com.novatech.cybertech.entities.valueObjects.VatBreakdownLine;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring")
public interface CreditNoteMapper {

    @Mapping(target = "vatBreakdown", expression = "java(mapVatBreakdown(entity.getVatBreakdown()))")
    @Mapping(target = "pdfAvailable", expression = "java(entity.getPdfKey() != null)")
    CreditNoteResponseDto toResponseDto(CreditNoteEntity entity);

    default List<VatBreakdownDto> mapVatBreakdown(final List<VatBreakdownLine> vatBreakdown) {
        return VatBreakdownDto.fromAll(vatBreakdown);
    }
}
