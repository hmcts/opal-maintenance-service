package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantAliasEntity;
import uk.gov.hmcts.opal.entity.ApplicantRelationshipEntity;
import uk.gov.hmcts.opal.event.ApplicantAccountPersonalDataEvent;
import uk.gov.hmcts.opal.exception.ApplicantAccountError;
import uk.gov.hmcts.opal.exception.ApplicantAccountException;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.mapper.ApplicantAccountGetMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountRepository;
import uk.gov.hmcts.opal.repository.ApplicantAliasRepository;
import uk.gov.hmcts.opal.repository.ApplicantRelationshipRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ApplicantAccountReader {

    private final ApplicantRelationshipRepository relationships;
    private final ApplicantAccountRepository accounts;
    private final ApplicantAliasRepository aliases;
    private final ApplicantAccountGetMapper mapper;
    private final JsonMapper json;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final OpenApiSchemaValidator schemas;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VersionedResponse<ApplicantAccountGetResponse> read(Long applicantId,
                                                              ApplicantAccountAccess.Viewer viewer) {
        ApplicantRelationshipEntity relationship = resolve(applicantId);
        ApplicantCreditorEntity account = accounts.findById(applicantId)
            .orElseThrow(() -> new EntityNotFoundException("Applicant account not found"));
        if (account.getVersionNumber() == null || account.getVersionNumber() < 0) {
            throw new ApplicantAccountException(ApplicantAccountError.VERSION_UNAVAILABLE,
                "The Applicant account does not have a usable governing version");
        }
        if (account.getParty() == null) {
            throw new IllegalStateException("Applicant account has no Party");
        }
        boolean individual = !Boolean.TRUE.equals(account.getParty().getOrganisation());
        var storedAliases = individual
            ? aliases.findByPartyIdOrderBySequenceNumberAscIdAsc(account.getParty().getId())
            : List.<ApplicantAliasEntity>of();
        var response = mapper.toResponse(account, relationship.getRespondentAccountId(), relationship.getId(),
            storedAliases, viewer.canViewBanking(account.getBusinessUnitId()), json,
            LocalDate.now(clock.withZone(ZoneOffset.UTC)));
        validateResponse(response);
        if (individual) {
            Set<Long> contacts = account.getThirdParty() == null ? Set.of() : Set.of(account.getThirdParty().getId());
            events.publishEvent(new ApplicantAccountPersonalDataEvent(viewer.userId(), viewer.ipAddress(),
                clock.instant(), Set.of(account.getParty().getId()), contacts));
        }
        return new VersionedResponse<>(response, account.getVersionNumber());
    }

    private void validateResponse(ApplicantAccountGetResponse response) {
        try {
            schemas.validate("ApplicantAccountGetResponse", json.writeValueAsBytes(response));
        } catch (RuntimeException exception) {
            // Stored values and schema/parser diagnostics must not escape as request errors or personal data.
            throw new IllegalStateException("Invalid stored Applicant account representation");
        }
    }

    private ApplicantRelationshipEntity resolve(Long applicantId) {
        List<ApplicantRelationshipEntity> matches = relationships.findApplicants(applicantId);
        if (matches.isEmpty()) {
            throw new EntityNotFoundException("Applicant account not found");
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("Conflicting Applicant associations");
        }
        return matches.getFirst();
    }
}
