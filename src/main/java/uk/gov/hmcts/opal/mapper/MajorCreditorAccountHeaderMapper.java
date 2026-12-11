package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import uk.gov.hmcts.opal.dto.MajorCreditorAccountHeaderData;
import uk.gov.hmcts.opal.generated.model.MajorCreditorAccountHeaderSummaryResponse;

@Mapper(componentModel = "spring")
public interface MajorCreditorAccountHeaderMapper {
    @Mapping(target = "accountType", constant = "MAJOR_CREDITOR")
    MajorCreditorAccountHeaderSummaryResponse toResponse(MajorCreditorAccountHeaderData row);
}
