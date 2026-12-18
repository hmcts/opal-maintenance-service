package uk.gov.hmcts.opal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openapitools.jackson.nullable.JsonNullable;
import uk.gov.hmcts.opal.generated.model.MajorCreditorReferenceDataItem;
import uk.gov.hmcts.opal.generated.model.MajorCreditorReferenceDataResponse;
import uk.gov.hmcts.opal.mapper.MajorCreditorMapper;
import uk.gov.hmcts.opal.repository.MajorCreditorRepository;

@ExtendWith(MockitoExtension.class)
class MajorCreditorServiceTest {
    @Mock
    private MajorCreditorReferenceDataService referenceDataService;
    @Mock
    private MajorCreditorRepository repository;
    @Spy
    private MajorCreditorMapper mapper = Mappers.getMapper(MajorCreditorMapper.class);
    @InjectMocks
    private MajorCreditorService service;

    @Test
    void enrichesLinkedAndUnlinkedReferencesWithoutMutatingCachedData() {
        var linked = MajorCreditorReferenceDataItem.builder().majorCreditorId(901L).build();
        var unlinked = MajorCreditorReferenceDataItem.builder().majorCreditorId(902L).build();
        when(referenceDataService.getMajorCreditors((short) 44, false, true)).thenReturn(
            MajorCreditorReferenceDataResponse.builder().count(2).refData(List.of(linked, unlinked)).build());
        when(repository.findLinkedAccounts((short) 44, List.of(901L, 902L)))
            .thenReturn(List.of(link(901L, 8000000001L)));

        var response = service.getMajorCreditors((short) 44, false, true);

        assertThat(response.getCount()).isEqualTo(2);
        assertThat(response.getRefData().get(0).getCreditorAccountId()).isEqualTo(JsonNullable.of(8000000001L));
        assertThat(response.getRefData().get(1).getCreditorAccountId()).isEqualTo(JsonNullable.of(null));
        assertThat(linked.getCreditorAccountId()).isEqualTo(JsonNullable.undefined());
        assertThat(unlinked.getCreditorAccountId()).isEqualTo(JsonNullable.undefined());
    }

    @Test
    void rejectsDuplicateAccountLinks() {
        var item = MajorCreditorReferenceDataItem.builder().majorCreditorId(901L).build();
        when(referenceDataService.getMajorCreditors((short) 44, null, null)).thenReturn(
            MajorCreditorReferenceDataResponse.builder().count(1).refData(List.of(item)).build());
        when(repository.findLinkedAccounts((short) 44, List.of(901L)))
            .thenReturn(List.of(link(901L, 81L), link(901L, 82L)));

        assertThatIllegalStateException().isThrownBy(() -> service.getMajorCreditors((short) 44, null, null));
    }

    @Test
    void preservesAnEmptyReferenceResponse() {
        when(referenceDataService.getMajorCreditors((short) 44, null, null)).thenReturn(
            MajorCreditorReferenceDataResponse.builder().count(0).refData(List.of()).build());
        assertThat(service.getMajorCreditors((short) 44, null, null).getRefData()).isEmpty();
    }

    private MajorCreditorRepository.AccountLink link(Long referenceId, Long accountId) {
        return new MajorCreditorRepository.AccountLink() {
            public Long getMajorCreditorId() {
                return referenceId;
            }

            public Long getCreditorAccountId() {
                return accountId;
            }
        };
    }
}
