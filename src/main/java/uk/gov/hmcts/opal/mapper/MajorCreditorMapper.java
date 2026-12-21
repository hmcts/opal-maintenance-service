package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import org.openapitools.jackson.nullable.JsonNullable;
import uk.gov.hmcts.opal.generated.model.MajorCreditorReferenceDataItem;
import uk.gov.hmcts.opal.repository.MajorCreditorWithAccount;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface MajorCreditorMapper {

    @Mapping(target = ".", source = "majorCreditor")
    @Mapping(source = "countryId", target = "countryId")
    @Mapping(source = "countryName", target = "countryName")
    MajorCreditorReferenceDataItem toReferenceDataItem(MajorCreditorWithAccount row);

    default <T> JsonNullable<T> mapToJsonNullable(T value) {
        return JsonNullable.of(value);
    }
}
