package uk.gov.hmcts.opal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.entity.CreditorAccountType.MJ;

import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.opal.entity.MajorCreditorEntity;
import uk.gov.hmcts.opal.generated.model.MajorCreditorReferenceDataItem;
import uk.gov.hmcts.opal.mapper.MajorCreditorMapper;
import uk.gov.hmcts.opal.repository.MajorCreditorRepository;
import uk.gov.hmcts.opal.repository.MajorCreditorWithAccount;

@ExtendWith(MockitoExtension.class)
@DisplayName("PO-10254 MajorCreditorService")
class MajorCreditorServiceTest {

    @Mock
    private MajorCreditorRepository repository;

    @Mock
    private MajorCreditorMapper mapper;

    @InjectMocks
    private MajorCreditorService service;

    @ParameterizedTest(name = "centralAuthority={0}, active={1}")
    @MethodSource("filterCombinations")
    void forwardsEveryFilterCombinationAndBuildsTheResponse(
        @Nullable Boolean centralAuthority,
        @Nullable Boolean active
    ) {
        MajorCreditorEntity entity = MajorCreditorEntity.builder().majorCreditorId(901L).build();
        var row = new MajorCreditorWithAccount(entity, null, null, 5000000201L, "00201A");
        MajorCreditorReferenceDataItem item = MajorCreditorReferenceDataItem.builder()
            .majorCreditorId(901L)
            .build();
        when(repository.findMajorCreditors((short) 77, centralAuthority, active, MJ))
            .thenReturn(List.of(row));
        when(mapper.toReferenceDataItem(row)).thenReturn(item);

        var response = service.getMajorCreditors((short) 77, centralAuthority, active);

        assertThat(response.getCount()).isEqualTo(1);
        assertThat(response.getRefData()).containsExactly(item);
        verify(repository).findMajorCreditors((short) 77, centralAuthority, active, MJ);
        verify(mapper).toReferenceDataItem(row);
    }

    @Test
    void returnsZeroAndAnEmptyArray() {
        when(repository.findMajorCreditors((short) 77, null, null, MJ)).thenReturn(List.of());

        var response = service.getMajorCreditors((short) 77, null, null);

        assertThat(response.getCount()).isZero();
        assertThat(response.getRefData()).isEmpty();
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsMultipleAccountsForOneReferenceBeforeMapping() {
        var entity = MajorCreditorEntity.builder().majorCreditorId(901L).build();
        when(repository.findMajorCreditors((short) 44, null, null, MJ)).thenReturn(List.of(
            new MajorCreditorWithAccount(entity, null, null, 5000000201L, "00201A"),
            new MajorCreditorWithAccount(entity, null, null, 5000000202L, "00202A")));

        assertThatIllegalStateException().isThrownBy(() -> service.getMajorCreditors((short) 44, null, null));
        verifyNoInteractions(mapper);
    }

    private static Stream<Arguments> filterCombinations() {
        return Stream.<Boolean>of(null, false, true)
            .flatMap(centralAuthority -> Stream.<Boolean>of(null, false, true)
                .map(active -> Arguments.of(centralAuthority, active)));
    }
}
