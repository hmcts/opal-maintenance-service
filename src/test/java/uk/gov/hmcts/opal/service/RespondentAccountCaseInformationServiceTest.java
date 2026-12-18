package uk.gov.hmcts.opal.service;

import jakarta.persistence.PersistenceException;
import org.hibernate.exception.GenericJDBCException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.exception.RespondentAccountAuditException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateAuthority;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateRequest;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateResponse;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

import java.sql.SQLException;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RespondentAccountCaseInformationServiceTest {
    private final RespondentAccountCaseTypeUpdater caseType = mock(RespondentAccountCaseTypeUpdater.class);
    private final RespondentAccountCommentUpdater comment = mock(RespondentAccountCommentUpdater.class);
    private final RespondentAccountAuthorityUpdater authority = mock(RespondentAccountAuthorityUpdater.class);
    private final RespondentAccountCaseInformationRepository repository =
        mock(RespondentAccountCaseInformationRepository.class);
    private final RespondentAccountCaseInformationService service = new RespondentAccountCaseInformationService(
        caseType, comment, authority, repository, new IfMatchValidator());
    private final VersionedResponse<RespondentAccountUpdateResponse> saved =
        new VersionedResponse<>(new RespondentAccountUpdateResponse(), 8L);

    @Test
    void delegatesCaseTypeToItsUpdater() {
        var request = new RespondentAccountUpdateRequest()
            .caseType(RespondentAccountUpdateRequest.CaseTypeEnum.fromValue("REMO In"));
        when(caseType.update(930001L, "\"7\"", request)).thenReturn(saved);
        assertThat(service.update(930001L, "\"7\"", request)).isSameAs(saved);
        verifyNoInteractions(comment, authority, repository);
    }

    @Test
    void delegatesAnEmptyCommentToItsUpdaterForRemoval() {
        var request = new RespondentAccountUpdateRequest().accountComment("");
        when(comment.update(930001L, "\"7\"", request)).thenReturn(saved);
        assertThat(service.update(930001L, "\"7\"", request)).isSameAs(saved);
        verifyNoInteractions(caseType, authority, repository);
    }

    @Test
    void delegatesAuthorityToItsUpdater() {
        var request = new RespondentAccountUpdateRequest().authority(new RespondentAccountUpdateAuthority()
            .centralAuthorityId(null).remoReference(null).caReference(null));
        when(authority.update(930001L, "\"7\"", request)).thenReturn(saved);
        assertThat(service.update(930001L, "\"7\"", request)).isSameAs(saved);
        verifyNoInteractions(caseType, comment, repository);
    }

    @Test
    void returnsConflictWhenTheAccountVersionChangedBeforeAnAuditFailure() {
        var request = new RespondentAccountUpdateRequest().accountComment("Updated comment");
        when(comment.update(930001L, "\"7\"", request))
            .thenThrow(new RespondentAccountAuditException("Audit failed"));
        when(repository.findVersionNumber(930001L)).thenReturn(Optional.of(8L));

        assertThatThrownBy(() -> service.update(930001L, "\"7\"", request))
            .isInstanceOf(ResourceConflictException.class)
            .hasMessage("Respondent account changed since it was loaded");

        verify(comment).update(930001L, "\"7\"", request);
        verify(repository).findVersionNumber(930001L);
        verifyNoInteractions(caseType, authority);
    }

    @ParameterizedTest
    @MethodSource("unconfirmedVersionChanges")
    void preservesTheAuditFailureWithoutAConfirmedVersionChange(Optional<Long> currentVersion) {
        var request = new RespondentAccountUpdateRequest().accountComment("Updated comment");
        var auditFailure = new RespondentAccountAuditException("Audit failed");
        when(comment.update(930001L, "\"7\"", request)).thenThrow(auditFailure);
        when(repository.findVersionNumber(930001L)).thenReturn(currentVersion);

        assertThatThrownBy(() -> service.update(930001L, "\"7\"", request)).isSameAs(auditFailure);

        verify(comment).update(930001L, "\"7\"", request);
        verifyNoInteractions(caseType, authority);
    }

    @ParameterizedTest
    @MethodSource("versionReadFailures")
    void preservesTheAuditFailureWhenTheClassificationReadFails(RuntimeException readFailure) {
        var request = new RespondentAccountUpdateRequest().accountComment("Updated comment");
        var auditFailure = new RespondentAccountAuditException("Audit failed");
        when(comment.update(930001L, "\"7\"", request)).thenThrow(auditFailure);
        when(repository.findVersionNumber(930001L)).thenThrow(readFailure);

        assertThatThrownBy(() -> service.update(930001L, "\"7\"", request)).isSameAs(auditFailure);

        verify(comment).update(930001L, "\"7\"", request);
        verifyNoInteractions(caseType, authority);
    }

    @ParameterizedTest
    @MethodSource("nonAuditFailures")
    void preservesOtherFailuresWithoutQueryingTheVersion(RuntimeException failure) {
        var request = new RespondentAccountUpdateRequest().accountComment("Updated comment");
        when(comment.update(930001L, "\"7\"", request)).thenThrow(failure);

        assertThatThrownBy(() -> service.update(930001L, "\"7\"", request)).isSameAs(failure);

        verifyNoInteractions(caseType, authority, repository);
    }

    @ParameterizedTest
    @MethodSource("sensitivePersistenceFailures")
    void preservesTheFailureCategoryAndSafeSqlStateWithoutDatabaseValues(String category, String sqlState) {
        var request = new RespondentAccountUpdateRequest().accountComment("Updated comment");
        var privateCause = new SQLException("PRIVATE_DATABASE_VALUE", sqlState);
        RuntimeException failure = switch (category) {
            case "jdbc" -> new GenericJDBCException("PRIVATE_DATABASE_VALUE", privateCause, "PRIVATE_DATABASE_VALUE");
            case "jpa" -> new JpaSystemException(new PersistenceException("PRIVATE_DATABASE_VALUE", privateCause));
            default -> new TransactionSystemException("PRIVATE_DATABASE_VALUE", privateCause);
        };
        when(comment.update(930001L, "\"7\"", request)).thenThrow(failure);

        assertThatThrownBy(() -> service.update(930001L, "\"7\"", request))
            .isInstanceOf(failure.getClass()).isNotSameAs(failure).hasMessageNotContaining("PRIVATE_DATABASE_VALUE")
            .satisfies(safeFailure -> {
                var safeCause = NestedExceptionUtils.getMostSpecificCause(safeFailure);
                assertThat(safeCause).isInstanceOf(SQLException.class).isNotSameAs(privateCause)
                    .hasMessageNotContaining("PRIVATE_DATABASE_VALUE");
                String expectedState = sqlState != null && sqlState.matches("[0-9A-Z]{5}") ? sqlState : null;
                assertThat(((SQLException) safeCause).getSQLState()).isEqualTo(expectedState);
                if (safeFailure instanceof GenericJDBCException jdbcFailure) {
                    assertThat(jdbcFailure.getSQL()).isNull();
                }
            });

        verify(comment).update(930001L, "\"7\"", request);
        verifyNoInteractions(caseType, authority, repository);
    }

    @Test
    void rejectsANullRequestBeforeChoosingAnUpdater() {
        assertThatThrownBy(() -> service.update(930001L, "\"7\"", null)).isInstanceOf(OpalApiException.class);
        verifyNoInteractions(caseType, comment, authority, repository);
    }

    @ParameterizedTest
    @MethodSource("invalidEditorRequests")
    void rejectsMissingOrMultipleGroupsBeforeDelegation(RespondentAccountUpdateRequest request) {
        assertThatThrownBy(() -> service.update(930001L, "\"7\"", request))
            .isInstanceOf(OpalApiException.class)
            .hasMessage("Invalid request. Invalid case-information request");
        verifyNoInteractions(caseType, comment, authority, repository);
    }

    private static Stream<Optional<Long>> unconfirmedVersionChanges() {
        return Stream.of(Optional.empty(), Optional.of(7L), Optional.of(-1L));
    }

    private static Stream<RuntimeException> versionReadFailures() {
        return Stream.of(new DataAccessResourceFailureException("Version lookup unavailable"),
            new CannotCreateTransactionException("Version lookup transaction unavailable"));
    }

    private static Stream<RuntimeException> nonAuditFailures() {
        return Stream.of(new ResourceConflictException("Conflict already detected"),
            new DataAccessResourceFailureException("Database unavailable"),
            new IllegalStateException("Invalid account relationship"));
    }

    private static Stream<Arguments> sensitivePersistenceFailures() {
        return Stream.of("P0001", "40001", null, "PRIVATE_DATABASE_VALUE")
            .flatMap(state -> Stream.of(Arguments.of("jdbc", state), Arguments.of("jpa", state),
                Arguments.of("transaction", state)));
    }

    private static Stream<RespondentAccountUpdateRequest> invalidEditorRequests() {
        var caseType = RespondentAccountUpdateRequest.CaseTypeEnum.fromValue("REMO In");
        return Stream.of(
            new RespondentAccountUpdateRequest(),
            new RespondentAccountUpdateRequest().caseType(caseType).accountComment("Updated comment"),
            new RespondentAccountUpdateRequest().caseType(caseType).authority(new RespondentAccountUpdateAuthority()),
            new RespondentAccountUpdateRequest().accountComment("Updated comment")
                .authority(new RespondentAccountUpdateAuthority()),
            new RespondentAccountUpdateRequest().caseType(caseType).accountComment("Updated comment")
                .authority(new RespondentAccountUpdateAuthority())
        );
    }
}
