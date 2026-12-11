package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.MajorCreditorAccountAccess;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.dto.MajorCreditorAccountHeaderData;
import uk.gov.hmcts.opal.mapper.MajorCreditorAccountHeaderMapperImpl;
import uk.gov.hmcts.opal.repository.MajorCreditorAccountHeaderRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MajorCreditorAccountHeaderServiceTest {
    private final MajorCreditorAccountAccess access = mock(MajorCreditorAccountAccess.class);
    private final MajorCreditorAccountHeaderRepository source = mock(MajorCreditorAccountHeaderRepository.class);
    private MajorCreditorAccountHeaderService service;

    @BeforeEach
    void setup() throws Exception {
        var schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
        var reader = new MajorCreditorAccountHeaderReader(source, new MajorCreditorAccountHeaderMapperImpl(),
            JsonMapper.builder().build(), schemas);
        service = new MajorCreditorAccountHeaderService(access, reader);
        when(source.findHeaders(101L)).thenReturn(List.of(data(101L, 7L, "-12.75", true)));
    }

    @Test
    void returnsAllNineFieldsWithDistinctAccountAndMasterIdentitiesAndSignedPayout() {
        var result = service.getMajorCreditorAccountHeaderSummary(101L);
        var body = result.response();
        assertThat(result.version()).isEqualTo(7L);
        assertThat(body.getVersion()).isEqualTo(7L);
        assertThat(body.getCreditorAccountId()).isEqualTo("101");
        assertThat(body.getMajorCreditorId()).isEqualTo(201L);
        assertThat(body.getMajorCreditorName()).isEqualTo("Synthetic creditor");
        assertThat(body.getAccountNumber()).isEqualTo("SYNTHETIC101");
        assertThat(body.getAccountType().getValue()).isEqualTo("Major creditor");
        assertThat(body.getBusinessUnitId()).isEqualTo((short) 44);
        assertThat(body.getAwaitingPayout()).isEqualByComparingTo("-12.75");
        assertThat(body.getPaymentHold()).isTrue();
    }

    @Test
    void preservesZeroPayoutVersionAndFalseHold() {
        when(source.findHeaders(101L)).thenReturn(List.of(data(101L, 0L, "0.00", false)));
        var result = service.getMajorCreditorAccountHeaderSummary(101L);
        assertThat(result.version()).isZero();
        assertThat(result.response().getAwaitingPayout()).isZero();
        assertThat(result.response().getPaymentHold()).isFalse();
    }

    @Test
    void permissionDeniedBeforeDatabaseAccess() {
        doThrow(new AccessDeniedException("Denied")).when(access).requireViewer();
        assertThatThrownBy(() -> service.getMajorCreditorAccountHeaderSummary(101L))
            .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(source);
    }

    @Test
    void rejectsInvalidIdentifiersBeforeDatabaseAccess() {
        for (Long id : Arrays.asList(null, 0L, -1L)) {
            assertThatThrownBy(() -> service.getMajorCreditorAccountHeaderSummary(id))
                .isInstanceOf(OpalApiException.class);
        }
        verifyNoInteractions(source);
    }

    @Test
    void missingAccountUsesAgreedNotFoundReason() {
        when(source.findHeaders(101L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.getMajorCreditorAccountHeaderSummary(101L))
            .isInstanceOf(EntityNotFoundException.class).hasMessage("Major creditor account not found");
    }

    @Test
    void rejectsDuplicateRowsAndMismatchedIdentity() {
        var row = data(101L, 7L, "0", false);
        for (var rows : List.of(List.of(row, row), List.of(data(102L, 7L, "0", false)))) {
            when(source.findHeaders(101L)).thenReturn(rows);
            assertThatThrownBy(() -> service.getMajorCreditorAccountHeaderSummary(101L))
                .isInstanceOf(IllegalStateException.class).hasNoCause();
        }
    }

    @Test
    void invalidStoredValuesNeverLeakSchemaDiagnostics() {
        for (var row : List.of(data(101L, null, "0", false), data(101L, -1L, "0", false),
            data(101L, 7L, "0.001", false), data(101L, 7L, null, false), data(101L, 7L, "0", null))) {
            when(source.findHeaders(101L)).thenReturn(List.of(row));
            assertThatThrownBy(() -> service.getMajorCreditorAccountHeaderSummary(101L))
                .isInstanceOf(IllegalStateException.class).hasMessage("Invalid stored Major creditor header")
                .hasNoCause();
        }
    }

    @Test
    void transactionAcquisitionFailureUsesSharedDatabaseUnavailableHandler() {
        when(source.findHeaders(101L)).thenThrow(new CannotCreateTransactionException("SYNTHETIC_PRIVATE"));
        assertThatThrownBy(() -> service.getMajorCreditorAccountHeaderSummary(101L))
            .isInstanceOf(DataAccessResourceFailureException.class)
            .hasMessage("Major creditor header database is unavailable").hasNoCause();
    }

    private static MajorCreditorAccountHeaderData data(Long id, Long version, String payout, Boolean hold) {
        return new MajorCreditorAccountHeaderData(id, "SYNTHETIC101", 201L, "Synthetic creditor", (short) 44,
            version, payout == null ? null : new BigDecimal(payout), hold);
    }
}
