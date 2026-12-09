package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountUpdatePolicy;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.dto.ApplicantAccountEdit;
import uk.gov.hmcts.opal.dto.ApplicantAccountUpdateState;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.event.ApplicantAccountAlterationEvent;
import uk.gov.hmcts.opal.exception.ApplicantAccountError;
import uk.gov.hmcts.opal.exception.ApplicantAccountException;
import uk.gov.hmcts.opal.exception.RequestValidationError;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountUpdateRequest;
import uk.gov.hmcts.opal.mapper.ApplicantAccountGetMapper;
import uk.gov.hmcts.opal.mapper.ApplicantAccountUpdateMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountUpdateDataSource;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Objects;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;

/** Coordinates the Java transaction; the mocked adapter replaces all database-owned operations. */
@Service
@RequiredArgsConstructor
public class ApplicantAccountUpdater {
    private final ApplicantAccountUpdateDataSource source;
    private final MaintenanceUserService users;
    private final ApplicantAccountUpdatePolicy policy;
    private final ApplicantAccountUpdateMapper edits;
    private final ApplicantAccountGetMapper responses;
    private final OpenApiSchemaValidator schemas;
    private final JsonMapper json;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    @Transactional
    public VersionedResponse<ApplicantAccountGetResponse> update(Long id, long expectedVersion,
                                                                ApplicantAccountUpdateRequest request) {
        var matches = source.lockApplicants(id);
        if (matches.isEmpty()) {
            throw new EntityNotFoundException("Applicant account not found");
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("Conflicting Applicant associations");
        }
        var before = matches.getFirst();
        validateStored(id, before);
        final var user = users.requireAuthorisedUser(before.account().getBusinessUnitId(), ACCOUNT_MAINTENANCE);
        if (!Objects.equals(before.account().getVersionNumber(), expectedVersion)
            || expectedVersion == Long.MAX_VALUE) {
            throw new ApplicantAccountException(ApplicantAccountError.VERSION_UNAVAILABLE,
                "The governing Applicant account version is stale or unavailable");
        }
        schemas.validate("ApplicantAccountUpdateRequest", json.writeValueAsBytes(request));
        var edit = edits.toEdit(request);
        validateIdentity(edit, before);
        final boolean bankingVisible = policy.authoriseAndValidate(edit, before, user);
        var occurredAt = clock.instant();
        source.initialiseAudit(before, user);
        var saved = source.save(before, edit, user, occurredAt);
        source.flush();
        source.finaliseAudit(before, user);
        validateSaved(before, saved.state());
        long version = source.incrementVersion(id, expectedVersion);
        if (version != expectedVersion + 1) {
            throw new IllegalStateException("Invalid saved Applicant version");
        }
        var account = saved.state().account().toBuilder().versionNumber(version).build();
        var response = responses.toResponse(account, before.relationship().getRespondentAccountId(),
            before.relationship().getId(), saved.state().aliases(), bankingVisible, json,
            LocalDate.now(clock.withZone(ZoneOffset.UTC)));
        try {
            schemas.validate("ApplicantAccountGetResponse", json.writeValueAsBytes(response));
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Invalid saved Applicant representation");
        }
        events.publishEvent(new ApplicantAccountAlterationEvent(user.userId(), user.ipAddress(), occurredAt,
            saved.partyIds(), saved.thirdPartyContactIds()));
        return new VersionedResponse<>(response, version);
    }

    private static void validateStored(Long id, ApplicantAccountUpdateState state) {
        if (state.account() == null || state.relationship() == null || state.account().getParty() == null
            || state.account().getBusinessUnitId() == null || !id.equals(state.account().getId())
            || !id.equals(state.relationship().getAssociatedAccountId())
            || !"Applicant".equals(state.relationship().getAssociationType())
            || state.relationship().getId() == null || state.relationship().getRespondentAccountId() == null
            || state.account().getParty().getId() == null || state.account().getParty().getOrganisation() == null) {
            throw new IllegalStateException("Inconsistent stored Applicant association");
        }
    }

    private static void validateIdentity(ApplicantAccountEdit edit, ApplicantAccountUpdateState before) {
        if (!Objects.equals(edit.partyDetails().organisation(), before.account().getParty().getOrganisation())) {
            throw invalid("Applicant type cannot be changed");
        }
        if (edit.aliases() == null) {
            return;
        }
        var ids = new HashSet<Long>();
        var sequences = new HashSet<Integer>();
        for (var alias : edit.aliases()) {
            if (!sequences.add(alias.sequenceNumber())) {
                throw invalid("Alias sequence numbers must be distinct");
            }
            if (alias.aliasId() != null) {
                var retained = before.aliases().stream().filter(value -> alias.aliasId().equals(value.getId()))
                    .filter(value -> before.account().getParty().getId().equals(value.getPartyId()))
                    .findFirst().orElseThrow(() -> invalid("Alias does not belong to this Applicant"));
                if (!ids.add(alias.aliasId())
                    || !Objects.equals(alias.sequenceNumber(), retained.getSequenceNumber())) {
                    throw invalid("Retained alias identity and sequence cannot be changed");
                }
            }
        }
    }

    private static void validateSaved(ApplicantAccountUpdateState before, ApplicantAccountUpdateState saved) {
        validateStored(before.account().getId(), saved);
        if (!Objects.equals(before.account().getParty().getId(), saved.account().getParty().getId())
            || !Objects.equals(before.account().getParty().getOrganisation(),
                saved.account().getParty().getOrganisation())
            || !Objects.equals(before.account().getAccountNumber(), saved.account().getAccountNumber())
            || !Objects.equals(before.account().getBusinessUnitId(), saved.account().getBusinessUnitId())
            || !Objects.equals(before.relationship().getId(), saved.relationship().getId())
            || !Objects.equals(before.relationship().getRespondentAccountId(),
                saved.relationship().getRespondentAccountId())) {
            throw new IllegalStateException("Saved Applicant identities do not match the account");
        }
    }

    private static OpalApiException invalid(String message) {
        return new OpalApiException(RequestValidationError.INVALID_REQUEST, message);
    }
}
