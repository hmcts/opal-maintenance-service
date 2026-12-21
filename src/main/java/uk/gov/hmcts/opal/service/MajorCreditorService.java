package uk.gov.hmcts.opal.service;

import static uk.gov.hmcts.opal.entity.CreditorAccountType.MJ;

import java.util.HashSet;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.generated.model.MajorCreditorReferenceDataItem;
import uk.gov.hmcts.opal.generated.model.MajorCreditorReferenceDataResponse;
import uk.gov.hmcts.opal.mapper.MajorCreditorMapper;
import uk.gov.hmcts.opal.repository.MajorCreditorRepository;

@Service
@RequiredArgsConstructor
public class MajorCreditorService {

    private final MajorCreditorRepository repository;
    private final MajorCreditorMapper mapper;

    @Cacheable(
        cacheNames = "majorCreditorReferenceDataCache",
        key = "#businessUnitId + '_'"
            + " + (#centralAuthority == null ? 'noFilter' : #centralAuthority.toString())"
            + " + '_' + (#active == null ? 'noFilter' : #active.toString())"
    )
    @Transactional(readOnly = true)
    public MajorCreditorReferenceDataResponse getMajorCreditors(
        Short businessUnitId,
        @Nullable Boolean centralAuthority,
        @Nullable Boolean active
    ) {
        var rows = repository.findMajorCreditors(businessUnitId, centralAuthority, active, MJ);
        var referenceIds = new HashSet<Long>();
        for (var row : rows) {
            if (!referenceIds.add(row.majorCreditor().getMajorCreditorId())) {
                throw new IllegalStateException("Multiple accounts linked to a Major Creditor");
            }
        }

        List<MajorCreditorReferenceDataItem> refData = rows.stream()
            .map(mapper::toReferenceDataItem)
            .toList();

        return MajorCreditorReferenceDataResponse.builder()
            .count(refData.size())
            .refData(refData)
            .build();
    }
}
