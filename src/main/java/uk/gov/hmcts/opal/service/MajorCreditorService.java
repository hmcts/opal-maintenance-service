package uk.gov.hmcts.opal.service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.generated.model.MajorCreditorReferenceDataItem;
import uk.gov.hmcts.opal.generated.model.MajorCreditorReferenceDataResponse;
import uk.gov.hmcts.opal.mapper.MajorCreditorMapper;
import uk.gov.hmcts.opal.repository.MajorCreditorRepository;

@Service
@RequiredArgsConstructor
public class MajorCreditorService {

    private final MajorCreditorReferenceDataService referenceDataService;
    private final MajorCreditorRepository repository;
    private final MajorCreditorMapper mapper;

    @Transactional(readOnly = true)
    public MajorCreditorReferenceDataResponse getMajorCreditors(
        Short businessUnitId,
        @Nullable Boolean centralAuthority,
        @Nullable Boolean active
    ) {
        var references = referenceDataService.getMajorCreditors(businessUnitId, centralAuthority, active);
        List<Long> referenceIds = references.getRefData().stream()
            .map(MajorCreditorReferenceDataItem::getMajorCreditorId).toList();
        Map<Long, MajorCreditorRepository.AccountLink> accounts = referenceIds.isEmpty() ? Map.of()
            : repository.findLinkedAccounts(businessUnitId, referenceIds).stream().collect(Collectors.toMap(
                MajorCreditorRepository.AccountLink::getMajorCreditorId,
                Function.identity(),
                (first, second) -> {
                    throw new IllegalStateException("Multiple live accounts linked to a Major Creditor");
                }));
        var items = references.getRefData().stream().map(reference -> {
            var account = accounts.get(reference.getMajorCreditorId());
            return mapper.withAccountId(reference, account == null ? null : account.getCreditorAccountId());
        }).toList();
        return MajorCreditorReferenceDataResponse.builder().count(items.size()).refData(items).build();
    }
}
