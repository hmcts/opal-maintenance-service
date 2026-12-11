package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.opal.event.AccountParticipantCategory;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderPartyDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderIndividualDetails;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyAlias;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyContact;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyDetails;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyEmployment;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyThirdParty;
import org.slf4j.MDC;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.event.AccountConsultationEvent;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.opal.event.AccountParticipantCategory.RESPONDENT;

class ConsultationLoggerTest {

    private static final MaintenanceUser USER =
        new MaintenanceUser(123L, "synthetic-bu-user", "Synthetic user", "192.0.2.1");
    private static final Instant NOW = Instant.parse("2026-11-24T12:00:00Z");

    private final List<Object> events = new ArrayList<>();
    private final ConsultationLogger logger = new ConsultationLogger(events::add);


    @ParameterizedTest
    @CsvSource({"false,true,2", "true,true,1", "false,false,1", "true,false,0"})
    void summarySelectsOnlyReturnedIndividuals(boolean organisation, boolean linked, int categoryCount)
        throws java.io.IOException {
        try (var input = getClass().getResourceAsStream("/account-details/minor-creditor-at-a-glance.json")) {
            var response = tools.jackson.databind.json.JsonMapper.builder().build()
                .readValue(input, MinorCreditorAccountAtAGlanceResponse.class);
            response.getPartyDetails().organisation(organisation);
            if (!linked) {
                response.respondentAccountId(null).respondentAccountNumber(null).respondentIndividualDetails(null);
            }
            logger.logConsultation(930111L, response, USER, NOW);

            if (categoryCount == 0) {
                assertThat(events).isEmpty();
            } else {
                assertThat(events).singleElement().isInstanceOfSatisfying(AccountConsultationEvent.class, event -> {
                    assertThat(event.participantIdsByCategory()).hasSize(categoryCount);
                    assertThat(event.participantIdsByCategory().containsKey(AccountParticipantCategory.MINOR_CREDITOR))
                        .isEqualTo(!organisation);
                    assertThat(event.participantIdsByCategory().containsKey(RESPONDENT)).isEqualTo(linked);
                    if (!organisation) {
                        assertThat(event.participantIdsByCategory().get(AccountParticipantCategory.MINOR_CREDITOR))
                            .containsExactly(940111L);
                    }
                    if (linked) {
                        assertThat(event.participantIdsByCategory().get(RESPONDENT)).containsExactly(930111L);
                    }
                    assertThat(event.userId()).isEqualTo(USER.userId());
                    assertThat(event.occurredAt()).isEqualTo(NOW);
                    assertThat(event.ipAddress()).isEqualTo("192.0.2.1");
                    assertThat(event.operationId()).isNotBlank();
                });
            }
        }
    }

    @Test
    void summaryKeepsTheSameNumericIdInDifferentCategories() throws java.io.IOException {
        try (var input = getClass().getResourceAsStream("/account-details/minor-creditor-at-a-glance.json")) {
            var response = tools.jackson.databind.json.JsonMapper.builder().build()
                .readValue(input, MinorCreditorAccountAtAGlanceResponse.class);

            logger.logConsultation(940111L, response, USER, NOW);

            assertThat(events).singleElement().isInstanceOfSatisfying(AccountConsultationEvent.class, event ->
                assertThat(event.participantIdsByCategory()).containsExactlyInAnyOrderEntriesOf(
                    Map.of(AccountParticipantCategory.MINOR_CREDITOR, List.of(940111L),
                        RESPONDENT, List.of(940111L))));
        }
    }

    @Test
    void summaryCannotPublishRespondentPersonalDataWithoutItsSourceId() throws java.io.IOException {
        try (var input = getClass().getResourceAsStream("/account-details/minor-creditor-at-a-glance.json")) {
            var response = tools.jackson.databind.json.JsonMapper.builder().build()
                .readValue(input, MinorCreditorAccountAtAGlanceResponse.class);

            assertThatThrownBy(() -> logger.logConsultation(null, response, USER, NOW))
                .isInstanceOf(IllegalStateException.class);
            assertThat(events).isEmpty();
        }
    }

    @AfterEach
    void clearLoggingContext() {
        MDC.clear();
    }

    @Test
    void minorCreditorUsesOnlyTheReturnedIndividualPartyId() {
        var response = new MinorCreditorAccountHeaderResponse().creditorAccountId("940001")
            .partyDetails(new MinorCreditorAccountHeaderPartyDetails().partyId("940011").organisation(false)
                .individualDetails(new MinorCreditorAccountHeaderIndividualDetails()
                    .forenames("Sarah").surname("Walker")));

        logger.logConsultation(response, USER, NOW);

        assertThat(events).singleElement().isInstanceOfSatisfying(AccountConsultationEvent.class, event ->
            assertThat(event.participantIdsByCategory()).containsExactlyEntriesOf(
                Map.of(AccountParticipantCategory.MINOR_CREDITOR, List.of(940011L))));
    }

    @Test
    void minorCreditorOrganisationAndAbsentNamesProduceNoEvent() {
        var party = new MinorCreditorAccountHeaderPartyDetails().partyId("940011").organisation(true)
            .individualDetails(new MinorCreditorAccountHeaderIndividualDetails().forenames("Sarah"));
        var response = new MinorCreditorAccountHeaderResponse().partyDetails(party);
        logger.logConsultation(response, USER, NOW);
        party.organisation(false).individualDetails(new MinorCreditorAccountHeaderIndividualDetails());
        logger.logConsultation(response, USER, NOW);

        assertThat(events).isEmpty();
    }

    @Test
    void minorCreditorReturnedPersonalDataWithoutPartyIdFailsBeforePublication() {
        var response = new MinorCreditorAccountHeaderResponse().partyDetails(
            new MinorCreditorAccountHeaderPartyDetails().organisation(false).individualDetails(
                new MinorCreditorAccountHeaderIndividualDetails().forenames("Sarah")));

        assertThatThrownBy(() -> logger.logConsultation(response, USER, NOW))
            .isInstanceOf(IllegalStateException.class);
        assertThat(events).isEmpty();
    }

    @Test
    void noReturnedPersonalDataProducesNoConsultationEvent() {
        logger.logConsultation(900011L,
            new RespondentAccountAtAGlanceResponse(),
            USER, NOW);

        assertThat(events).isEmpty();
    }

    @Test
    void headerWithoutReturnedPersonalDataHasNoConsultationEvent() {
        logger.logConsultation(new RespondentAccountHeaderResponse().partyId("900011"), USER, NOW);

        assertThat(events).isEmpty();
    }

    @Test
    void headerNameSelectsOnlyThePartyIdReturnedInTheResponse() {
        var response = new RespondentAccountHeaderResponse()
            .respondentAccountId("900001").respondentAccountPartyId("900101").partyId("900011")
            .individualDetails(new RespondentAccountHeaderIndividual().forenames("James").surname("Taylor"));

        logger.logConsultation(response, USER, NOW);

        assertThat(events).singleElement().isInstanceOfSatisfying(AccountConsultationEvent.class, event -> {
            assertThat(event.participantIdsByCategory()).containsOnlyKeys(RESPONDENT)
                .containsEntry(RESPONDENT, List.of(900011L));
            assertThat(event.userId()).isEqualTo(123L);
            assertThat(event.ipAddress()).isEqualTo("192.0.2.1");
            assertThat(event.occurredAt()).isEqualTo(NOW);
            assertThat(event.operationId()).isNotBlank();
        });
    }

    @Test
    void headerPersonalDataWithoutPartyIdFailsBeforePublication() {
        var response = new RespondentAccountHeaderResponse().individualDetails(
            new RespondentAccountHeaderIndividual().forenames("James"));

        assertThatThrownBy(() -> logger.logConsultation(response, USER, NOW))
            .isInstanceOf(IllegalStateException.class);
        assertThat(events).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"false,false,1", "true,false,2", "false,true,2", "true,true,3"})
    void partyUsesActualReturnedParticipantGroups(boolean employer, boolean thirdParty, int count) {
        var party = new RespondentAccountPartyDetails().partyId("920011").individualDetails(
            new RespondentAccountPartyIndividual().forenames("Synthetic").surname("Respondent"));
        if (employer) {
            party.employmentDetails(new RespondentAccountPartyEmployment().employerName("Synthetic Employer"));
        }
        if (thirdParty) {
            party.thirdPartyDetails(new RespondentAccountPartyThirdParty().name("Synthetic Contact"));
        }
        var result = logParty(new RespondentAccountPartyResponse().respondentAccountParty(party));
        assertThat(result).hasSize(count).containsEntry(AccountParticipantCategory.RESPONDENT, List.of(920011L))
            .doesNotContainKey(AccountParticipantCategory.APPLICANT);
        if (employer) {
            assertThat(result).containsEntry(AccountParticipantCategory.EMPLOYER, List.of(920301L));
        }
        if (thirdParty) {
            assertThat(result).containsEntry(AccountParticipantCategory.THIRD_PARTY, List.of(920401L));
        }
    }

    @Test
    void aliasesAddNoParticipant() {
        var alias = new RespondentAccountPartyAlias().aliasId("920201").sequenceNumber(1)
            .forenames("Synthetic").surname("Alias");
        var individual = new RespondentAccountPartyIndividual().aliases(List.of(alias, alias));
        var response = new RespondentAccountPartyResponse().respondentAccountParty(
            new RespondentAccountPartyDetails().partyId("920011").individualDetails(individual));
        assertThat(logParty(response))
            .containsOnlyKeys(AccountParticipantCategory.RESPONDENT)
            .containsEntry(AccountParticipantCategory.RESPONDENT, List.of(920011L));
    }

    @Test
    void contactOnlySelectsTheRespondentAndEmptyPartyDataProducesNoParticipants() {
        assertThat(logParty(new RespondentAccountPartyResponse())).isEmpty();
        var party = new RespondentAccountPartyDetails().partyId("920011");
        assertThat(logParty(new RespondentAccountPartyResponse().respondentAccountParty(party)))
            .isEmpty();
        party.contactDetails(new RespondentAccountPartyContact().otherTelephoneNumber("01632 960001"));
        assertThat(logParty(new RespondentAccountPartyResponse().respondentAccountParty(party)))
            .containsOnlyKeys(AccountParticipantCategory.RESPONDENT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"respondent", "third-party", "employer"})
    void missingReturnedGroupIdentifierFailsSafely(String category) {
        var party = new RespondentAccountPartyDetails();
        switch (category) {
            case "respondent" -> party.individualDetails(new RespondentAccountPartyIndividual().forenames("Synthetic"));
            case "third-party" -> party.thirdPartyDetails(new RespondentAccountPartyThirdParty().name("Synthetic"));
            case "employer" ->
                party.employmentDetails(new RespondentAccountPartyEmployment().employerName("Synthetic"));
            default -> throw new IllegalArgumentException("Unexpected category");
        }
        assertThatThrownBy(() -> logger.logConsultation(null, null,
            new RespondentAccountPartyResponse().respondentAccountParty(party), USER, NOW))
            .isInstanceOf(IllegalStateException.class).hasNoCause();
        assertThat(events).isEmpty();
    }

    private Map<AccountParticipantCategory, List<Long>> logParty(RespondentAccountPartyResponse response) {
        logger.logConsultation(920301L, 920401L, response, USER, NOW);
        if (events.isEmpty()) {
            return Map.of();
        }
        assertThat(events).hasSize(1);
        var event = (AccountConsultationEvent) events.getFirst();
        assertThat(event.userId()).isEqualTo(USER.userId());
        assertThat(event.ipAddress()).isEqualTo(USER.ipAddress());
        assertThat(event.occurredAt()).isEqualTo(NOW);
        assertThat(event.operationId()).isNotBlank();
        return event.participantIdsByCategory();
    }
}
