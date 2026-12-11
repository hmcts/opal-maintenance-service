package uk.gov.hmcts.opal.logging;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.event.AccountConsultationEvent;
import uk.gov.hmcts.opal.event.AccountParticipantCategory;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderIndividualDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountApplicantIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountApplicantSummary;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyAddress;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyContact;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryAddress;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryContact;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryParty;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import static java.lang.Boolean.TRUE;
import static uk.gov.hmcts.opal.event.AccountParticipantCategory.APPLICANT;
import static uk.gov.hmcts.opal.event.AccountParticipantCategory.RESPONDENT;

/**
 * Selects participants whose personal data is returned and publishes their internal audit event. The listener sends the
 * Consultation log after commit; the event contains source record IDs and actor metadata only.
 */
@Component
@RequiredArgsConstructor
public class ConsultationLogger {

    private final ApplicationEventPublisher publisher;

    public void logConsultation(
        MinorCreditorAccountDetailsResponse response,
        MaintenanceUser user,
        Instant occurredAt
    ) {
        var party = response.getMinorCreditorAccountParty();
        // Bank details belong to this creditor account and use the creditor's Party identity.
        // Organisation-only details do not identify an individual for Consultation.
        if (!party.getPartyDetails().isOrganisation()) {
            publishConsultation(
                Map.of(AccountParticipantCategory.MINOR_CREDITOR,
                List.of(requirePartyId(party.getMinorCreditorPartyId()))),
                user,
                occurredAt);
        }
    }

    public void logConsultation(
        Long respondentPartyId,
        RespondentAccountAtAGlanceResponse response,
        MaintenanceUser user,
        Instant occurredAt
    ) {
        publishConsultation(resolve(respondentPartyId, response), user, occurredAt);
    }

    /**
     * Minor Creditor Header exposes only the selected Party's name and identifier.
     */
    public void logConsultation(
        MinorCreditorAccountHeaderResponse response,
        MaintenanceUser user,
        Instant occurredAt
    ) {
        var party = response.getPartyDetails();
        var individual = party.getIndividualDetails();
        if (!party.isOrganisation() && anyIndividualDetailsPresent(individual)) {
            publishConsultation(
                Map.of(
                    AccountParticipantCategory.MINOR_CREDITOR,
                    List.of(requirePartyId(party.getPartyId()))
                ),
                user,
                occurredAt
            );
        }
    }

    /**
     * The validated summary includes the creditor Party ID, but its linked Respondent omits the source Party key.
     * Select only individuals represented in the response; a false restriction flag is still personal information.
     */
    public void logConsultation(
        Long respondentPartyId,
        MinorCreditorAccountAtAGlanceResponse response,
        MaintenanceUser user,
        Instant occurredAt
    ) {
        Map<AccountParticipantCategory, List<Long>> participants = new EnumMap<>(AccountParticipantCategory.class);
        var party = response.getPartyDetails();
        if (!party.isOrganisation()) {
            participants.put(AccountParticipantCategory.MINOR_CREDITOR, List.of(requirePartyId(party.getPartyId())));
        }
        if (response.getRespondentIndividualDetails() != null) {
            participants.put(RESPONDENT, List.of(requirePartyId(respondentPartyId)));
        }
        publishConsultation(participants, user, occurredAt);
    }

    /**
     * Header returns its Party ID, so no separate identifier is needed from the stored projection.
     */
    public void logConsultation(
        RespondentAccountHeaderResponse response,
        MaintenanceUser user,
        Instant occurredAt
    ) {
        publishConsultation(resolve(response), user, occurredAt);
    }

    /**
     * Party returns its Party ID. Employment and third-party details omit their source record keys, so those keys are
     * supplied separately for the corresponding Consultation entries.
     */
    public void logConsultation(
        Long debtorDetailId,
        Long thirdPartyContactId,
        RespondentAccountPartyResponse response,
        MaintenanceUser user,
        Instant occurredAt
    ) {
        publishConsultation(resolve(debtorDetailId, thirdPartyContactId, response), user, occurredAt);
    }

    private static boolean anyIndividualDetailsPresent(MinorCreditorAccountHeaderIndividualDetails individual) {
        return individual != null
            && anyNonNull(
                individual.getTitle(),
                individual.getForenames(),
                individual.getSurname()
            );
    }

    private void publishConsultation(
        Map<AccountParticipantCategory, List<Long>> participantIdsByCategory,
        MaintenanceUser user,
        Instant occurredAt
    ) {
        if (!participantIdsByCategory.isEmpty()) {
            publisher.publishEvent(new AccountConsultationEvent(
                user.userId(),
                requestIp(user),
                occurredAt,
                LogUtil.getOrCreateOpalOperationId(),
                participantIdsByCategory
            ));
        }
    }

    /**
     * Selects participants from the response, which includes the Applicant Party ID but not the Respondent Party ID.
     * Stored information excluded from the response must not cause a person to be logged as having been viewed.
     *
     * @param respondentPartyId stored Respondent Party ID
     * @param response          mapped representation prepared for the caller
     * @return Party IDs grouped by role, or an empty map when no individual's personal data is returned
     */
    private Map<AccountParticipantCategory, List<Long>> resolve(
        Long respondentPartyId,
        RespondentAccountAtAGlanceResponse response
    ) {
        Map<AccountParticipantCategory, List<Long>> partyIdsByCategory =
            new EnumMap<>(AccountParticipantCategory.class);

        if (containsRespondentPersonalDetails(response)) {
            partyIdsByCategory.put(
                RESPONDENT, List.of(requirePartyId(respondentPartyId)));
        }

        var applicant = response.getApplicantAccountParty();
        if (containsApplicantPersonalDetails(applicant)) {
            partyIdsByCategory.put(
                APPLICANT, List.of(Long.valueOf(applicant.getApplicantPartyId())));
        }

        return partyIdsByCategory;
    }

    private Map<AccountParticipantCategory, List<Long>> resolve(RespondentAccountHeaderResponse response) {
        if (personalDetailsPresent(response.getIndividualDetails())) {
            return Map.of(RESPONDENT, List.of(requirePartyId(response.getPartyId())));
        }
        return Map.of();
    }

    private Map<AccountParticipantCategory, List<Long>> resolve(
        Long debtorDetailId, Long thirdPartyContactId, RespondentAccountPartyResponse response
    ) {
        Map<AccountParticipantCategory, List<Long>> participants = new EnumMap<>(AccountParticipantCategory.class);
        var returned = response.getRespondentAccountParty();
        if (returned == null) {
            return participants;
        }
        if (personalDetailsPresent(returned.getIndividualDetails())
            || addressDetailsPresent(returned.getAddressDetails())
            || contactDetailsPresent(returned.getContactDetails())) {
            participants.put(AccountParticipantCategory.RESPONDENT, List.of(requirePartyId(returned.getPartyId())));
        }
        var thirdParty = returned.getThirdPartyDetails();
        if (thirdParty != null && (
            anyNonNull(thirdParty.getName(), thirdParty.getRelationship(), thirdParty.getReference())
                || addressDetailsPresent(thirdParty.getAddress()))) {
            participants.put(
                AccountParticipantCategory.THIRD_PARTY,
                List.of(requireParticipantId(thirdPartyContactId))
            );
        }
        var employer = returned.getEmploymentDetails();
        if (employer != null && (anyNonNull(
            employer.getEmployerName(), employer.getEmployeeReference(),
            employer.getEmployerEmailAddress(), employer.getEmployerTelephoneNumber()
        )
            || addressDetailsPresent(employer.getEmployerAddress()))) {
            participants.put(
                AccountParticipantCategory.EMPLOYER,
                List.of(requireParticipantId(debtorDetailId))
            );
        }
        return participants;
    }

    private static Long requireParticipantId(Long id) {
        if (id == null) {
            throw new IllegalStateException("Returned personal data has no participant identifier");
        }
        return id;
    }

    private static boolean containsApplicantPersonalDetails(RespondentAccountApplicantSummary applicant) {
        if (applicant != null && applicantPersonalDetailsPresent(applicant.getPartyDetails())) {
            return true;
        }
        return false;
    }


    private static boolean containsRespondentPersonalDetails(RespondentAccountAtAGlanceResponse response) {
        return personalDetailsPresent(response.getIndividualDetails())
            || addressDetailsPresent(response.getAddressDetails())
            || contactDetailsPresent(response.getContactDetails());
    }

    private static boolean applicantPersonalDetailsPresent(RespondentAccountSummaryParty party) {
        return party != null
            && isIndividual(party)
            && personalDetailsPresent(party.getIndividualDetails());
    }

    private static boolean isIndividual(RespondentAccountSummaryParty party) {
        return !TRUE.equals(party.isOrganisation());
    }

    /**
     * Prevents returning personal data that cannot be attributed to a Party in the Consultation log.
     */
    private static Long requirePartyId(Long id) {
        if (id == null) {
            throw new IllegalStateException("Returned personal data has no Party identifier");
        }
        return id;
    }

    private static Long requirePartyId(String id) {
        // Header and Party expose decimal strings; retain the event's Long IDs and the existing missing-ID safeguard.
        return requirePartyId(id == null ? null : Long.valueOf(id));
    }

    private static boolean personalDetailsPresent(RespondentAccountHeaderIndividual value) {
        return value != null
            && anyNonNull(value.getTitle(), value.getForenames(), value.getSurname());
    }

    private static boolean personalDetailsPresent(RespondentAccountSummaryIndividual value) {
        return value != null
            && anyNonNull(
            value.getTitle(),
            value.getForenames(),
            value.getSurname(),
            value.getDateOfBirth(),
            value.isRestrictPersonalInformation()
        );
    }

    private static boolean personalDetailsPresent(RespondentAccountApplicantIndividual value) {
        return value != null
            && anyNonNull(
            value.getTitle(),
            value.getForenames(),
            value.getSurname(),
            value.isRestrictPersonalInformation()
        );
    }

    private static boolean personalDetailsPresent(RespondentAccountPartyIndividual value) {
        return value != null && (anyNonNull(
            value.getTitle(), value.getForenames(), value.getSurname(), value.getDateOfBirth(),
            value.getAge(), value.getNationalInsuranceNumber(), value.getOtherPersonalInformation(),
            value.isRestrictPersonalInformation(), value.getRestrictionReason()
        )
            || value.getAliases() != null && value.getAliases().stream()
            .anyMatch(alias -> anyNonNull(alias.getForenames(), alias.getSurname())));
    }

    private static boolean addressDetailsPresent(RespondentAccountSummaryAddress value) {
        return value != null
            && anyNonNull(
            value.getAddressLine1(),
            value.getAddressLine2(),
            value.getAddressLine3(),
            value.getAddressLine4(),
            value.getAddressLine5(),
            value.getPostcode(),
            value.getCountryId(),
            value.getCountryName()
        );
    }

    private static boolean addressDetailsPresent(RespondentAccountPartyAddress value) {
        return value != null && anyNonNull(
            value.getAddressLine1(), value.getAddressLine2(), value.getAddressLine3(),
            value.getAddressLine4(), value.getAddressLine5(), value.getPostcode(),
            value.getCountryId(), value.getCountryName()
        );
    }

    private static boolean contactDetailsPresent(RespondentAccountSummaryContact value) {
        return value != null && value.getPrimaryEmailAddress() != null;
    }

    private static boolean contactDetailsPresent(RespondentAccountPartyContact value) {
        return value != null && anyNonNull(
            value.getPrimaryEmailAddress(), value.getSecondaryEmailAddress(),
            value.getMainTelephoneNumber(), value.getOtherTelephoneNumber()
        );
    }

    private static boolean anyNonNull(Object... values) {
        // Presence matters: a returned false restriction flag is still information about the individual.
        return Stream.of(values).anyMatch(Objects::nonNull);
    }

    private static String requestIp(MaintenanceUser user) {
        if (user.ipAddress() != null && !user.ipAddress().isBlank()) {
            return user.ipAddress();
        }
        return LogUtil.getCurrentRequest()
            .map(HttpServletRequest::getRemoteAddr)
            .orElse(null);
    }
}
