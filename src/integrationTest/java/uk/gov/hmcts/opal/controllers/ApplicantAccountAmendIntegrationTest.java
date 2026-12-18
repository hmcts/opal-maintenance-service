package uk.gov.hmcts.opal.controllers;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenancePermission;
import uk.gov.hmcts.opal.service.AccountAmendmentAudit;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;
import org.mockito.ArgumentCaptor;


import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real HTTP, transaction and persistence; only flags, audit provider and logging transport are substituted. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true"})
@Sql(scripts = {"/draft-casefile/reference-fixtures.sql", "/applicant-amendment/account.sql"},
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(scripts = "/applicant-amendment/cleanup.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class ApplicantAccountAmendIntegrationTest extends BaseIntegrationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PATH = "/applicant-accounts/9000000003";
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private LDClientInterface flags;
    @MockitoBean private AccountAmendmentAudit audit;
    @MockitoBean private LoggingService transport;

    @BeforeEach
    void enable() {
        when(flags.boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), anyBoolean()))
            .thenReturn(true);
        when(transport.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void savesWholeFormReturnsRepresentationAndLogsAfterCommit() throws Exception {
        mvc.perform(request(form(), "\"7\"", true)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"8\""))
            .andExpect(jsonPath("$.respondent_account_id").value("101"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.forenames")
                .value("Changed"))
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT pay_by_bacs FROM creditor_accounts WHERE creditor_account_id=9000000003",
            Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT last_changed_date IS NOT NULL FROM parties WHERE party_id=9000000004",
            Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT last_changed_date IS NULL FROM creditor_accounts "
            + "WHERE creditor_account_id=9000000003", Boolean.class)).isTrue();
        var payload = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(transport).personalDataAccessLogAsync(payload.capture());
        assertThat(payload.getValue().getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
        assertThat(payload.getValue().getIndividuals()).extracting(i -> i.getType().getType() + ":" + i.getIdentifier())
            .containsExactly("RM_PARTY:9000000004");
        verify(audit).initialise(9000000003L);
        verify(audit).finalise(eq(9000000003L), eq((short) 1), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void addressOnlyEditPreservesSurnameOnlyApplicant(boolean explicitNull) throws Exception {
        jdbc.update("UPDATE parties SET forenames = NULL WHERE party_id = 9000000004");
        var body = unchangedForm();
        var individual = (ObjectNode) body.path("applicantDetails").path("party_details").path("individual_details");
        if (explicitNull) {
            individual.putNull("forenames");
        } else {
            individual.remove("forenames");
        }
        ((ObjectNode) body.path("applicantDetails").path("address"))
            .put("address_line_1", "Synthetic updated address");

        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"8\""))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.forenames")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.surname")
                .value("Applicant"));
        assertThat(jdbc.queryForObject("SELECT forenames FROM parties WHERE party_id=9000000004", String.class))
            .isNull();
        assertThat(jdbc.queryForObject("SELECT surname FROM parties WHERE party_id=9000000004", String.class))
            .isEqualTo("Applicant");
        assertThat(jdbc.queryForObject("SELECT address_line_1 FROM parties WHERE party_id=9000000004", String.class))
            .isEqualTo("Synthetic updated address");
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void setsBothCurrentPartyTelephoneColumns() throws Exception {
        var body = unchangedForm();
        ((ObjectNode) body.path("applicantDetails")).putObject("contact_details")
            .put("main_telephone_number", "SYNTHETIC_MAIN").put("other_telephone_number", "SYNTHETIC_OTHER");

        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"8\""))
            .andExpect(jsonPath("$.applicant_account_party.contact_details.main_telephone_number")
                .value("SYNTHETIC_MAIN"))
            .andExpect(jsonPath("$.applicant_account_party.contact_details.other_telephone_number")
                .value("SYNTHETIC_OTHER"));
        assertThat(jdbc.queryForObject("SELECT main_telephone_number FROM parties WHERE party_id=9000000004",
            String.class)).isEqualTo("SYNTHETIC_MAIN");
        assertThat(jdbc.queryForObject("SELECT other_telephone_number FROM parties WHERE party_id=9000000004",
            String.class)).isEqualTo("SYNTHETIC_OTHER");
    }

    @ParameterizedTest
    @ValueSource(strings = {"omittedContact", "omittedNumbers", "explicitNull"})
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void clearsBothCurrentPartyTelephoneColumns(String removal) throws Exception {
        jdbc.update("UPDATE parties SET main_telephone_number = 'SYNTHETIC_MAIN', "
            + "other_telephone_number = 'SYNTHETIC_OTHER' WHERE party_id = 9000000004");
        var body = unchangedForm();
        if (!removal.equals("omittedContact")) {
            var contact = ((ObjectNode) body.path("applicantDetails")).putObject("contact_details");
            if (removal.equals("explicitNull")) {
                contact.putNull("main_telephone_number").putNull("other_telephone_number");
            }
        }

        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"8\""))
            .andExpect(jsonPath("$.applicant_account_party.contact_details.main_telephone_number")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.contact_details.other_telephone_number")
                .doesNotHaveJsonPath());
        assertThat(jdbc.queryForObject("SELECT main_telephone_number FROM parties WHERE party_id=9000000004",
            String.class)).isNull();
        assertThat(jdbc.queryForObject("SELECT other_telephone_number FROM parties WHERE party_id=9000000004",
            String.class)).isNull();
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void staleVersionDoesNotWriteAuditOrPublish() throws Exception {
        mvc.perform(request(form(), "\"6\"", true)).andExpect(status().isConflict());
        unchanged();
        verifyNoInteractions(audit, transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void deniedPermissionDoesNotWrite() throws Exception {
        mvc.perform(request(form(), "\"7\"", false)).andExpect(status().isForbidden());
        unchanged();
        verifyNoInteractions(audit, transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void auditFailureRollsBackPartyAliasesContactAndVersion() throws Exception {
        doThrow(new IllegalStateException("PRIVATE_AUDIT")).when(audit).finalise(anyLong(), anyShort(), any());
        var body = form();
        ((ObjectNode) body.path("applicantDetails")).putObject("third_party_details")
            .put("third_party_name", "Synthetic contact").put("third_party_relationship", "Agent")
            .putObject("third_party_address").put("address_line_1", "Synthetic address").put("country", "5000000301");
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isInternalServerError());
        unchanged();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aliases WHERE party_id=9000000004", Integer.class))
            .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT third_party_contact_id IS NULL FROM creditor_accounts "
            + "WHERE creditor_account_id=9000000003", Boolean.class)).isTrue();
        verifyNoInteractions(transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void transportFailurePreservesHttp200AndCommittedSave() throws Exception {
        when(transport.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("PRIVATE_TRANSPORT"));
        mvc.perform(request(form(), "\"7\"", true)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT forenames FROM parties WHERE party_id=9000000004", String.class))
            .isEqualTo("Changed");
        assertThat(jdbc.queryForObject("SELECT version_number FROM creditor_accounts "
            + "WHERE creditor_account_id=9000000003",
            Long.class)).isEqualTo(8L);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void noChangeDoesNotUpdateTimestampsOrLogAndRemovesNoRetainedAlias() throws Exception {
        var body = form();
        var individual = (ObjectNode) body.path("applicantDetails").path("party_details").path("individual_details");
        individual.put("forenames", "Synthetic");
        individual.putArray("aliases").addObject().put("alias_id", "9000000005").put("sequence_number", 2)
            .put("forenames", "Synthetic").put("surname", "Alias");
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT last_changed_date IS NULL FROM parties WHERE party_id=9000000004",
            Boolean.class)).isTrue();
        verifyNoInteractions(transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void rejectsUnknownInputAndMissingHeaderBeforeAnyMutation() throws Exception {
        var body = form();
        ((ObjectNode) body.path("applicantDetails")).put("party_id", "9000000004");
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isBadRequest());
        mvc.perform(patch(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.ACCOUNT_MAINTENANCE))).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsBytes(form()))).andExpect(status().isBadRequest());
        unchanged();
        verifyNoInteractions(audit, transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void disabledFlagPreventsAccountReadOrAudit() throws Exception {
        when(flags.boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), anyBoolean()))
            .thenReturn(false);
        mvc.perform(request(form(), "\"7\"", true)).andExpect(status().isNotFound());
        unchanged();
        verifyNoInteractions(audit, transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void createsAliasesAndContactAndReturnsGeneratedIds() throws Exception {
        var body = form();
        ((ObjectNode) body.path("applicantDetails").path("party_details").path("individual_details"))
            .putArray("aliases").addObject().put("sequence_number", 1).put("forenames", "New").put("surname", "Alias");
        ((ObjectNode) body.path("applicantDetails")).putObject("third_party_details")
            .put("third_party_name", "Synthetic contact").put("third_party_relationship", "Agent")
            .putObject("third_party_address").put("address_line_1", "Synthetic address").put("country", "5000000301");
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.aliases[0].alias_id")
                .isString())
            .andExpect(jsonPath("$.applicant_account_party.third_party_details.third_party_name")
                .value("Synthetic contact"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aliases WHERE alias_id=9000000005", Integer.class))
            .isZero();
        var payload = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(transport).personalDataAccessLogAsync(payload.capture());
        assertThat(payload.getValue().getIndividuals()).hasSize(2);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void bankViewDoesNotGrantUnagreedBankAmendmentEntitlement() throws Exception {
        var body = form();
        ((ObjectNode) body.path("applicantDetails")).putObject("bank_account_type")
            .put("bank_account_type", "UK Bank").putObject("uk_bank_details")
            .put("account_name", "Synthetic").put("sort_code", "12-34-56")
            .put("account_number", "12345678").put("payment_reference", "Synthetic");
        mvc.perform(patch(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.ACCOUNT_MAINTENANCE, MaintenancePermission.VIEW_CREDITOR_BACS)))
            .header("If-Match", "\"7\"").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsBytes(body))).andExpect(status().isForbidden());
        unchanged();
        verifyNoInteractions(audit, transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void contactRemovalLogsOnlyRemovedContactAndRetainsEntityTimestamps() throws Exception {
        jdbc.update("INSERT INTO third_party_contact (third_party_contact_id, name_organisation, relationship, "
            + "address_line_1, country) VALUES (9000000006, 'Synthetic contact', 'Agent', "
            + "'Synthetic address', 5000000301)");
        jdbc.update("UPDATE creditor_accounts SET third_party_contact_id=9000000006 "
            + "WHERE creditor_account_id=9000000003");
        mvc.perform(request(unchangedForm(), "\"7\"", true)).andExpect(status().isOk());
        var payload = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(transport).personalDataAccessLogAsync(payload.capture());
        assertThat(payload.getValue().getIndividuals()).extracting(i -> i.getType().getType() + ":" + i.getIdentifier())
            .containsExactly("RM_THIRD_PARTY_CONTACT:9000000006");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM third_party_contact "
            + "WHERE third_party_contact_id=9000000006",
            Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT last_changed_date IS NULL FROM parties WHERE party_id=9000000004",
            Boolean.class)).isTrue();
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void organisationSavePreservesTypeAndDoesNotInventPersonalSubjects() throws Exception {
        jdbc.update("UPDATE parties SET organisation=true, organisation_name='Synthetic organisation', "
            + "foreign_authority_reference='OLD' WHERE party_id=9000000004");
        var body = form();
        var party = (ObjectNode) body.path("applicantDetails").path("party_details");
        party.put("organisation", true).remove("individual_details");
        party.putObject("organisation_details").put("organisation_name", "Changed organisation")
            .put("foreign_authority_reference", "NEW");
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.party_id").value("9000000004"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.organisation").value(true));
        verifyNoInteractions(transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void rejectsTypeChangeAndFutureBirthDateWithoutMutation() throws Exception {
        var body = form();
        ((ObjectNode) body.path("applicantDetails").path("party_details").path("individual_details"))
            .put("date_of_birth", "2999-01-01");
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isBadRequest());
        var party = (ObjectNode) body.path("applicantDetails").path("party_details");
        party.put("organisation", true).remove("individual_details");
        party.putObject("organisation_details").put("organisation_name", "Synthetic organisation")
            .put("foreign_authority_reference", "Synthetic");
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isBadRequest());
        unchanged();
        verifyNoInteractions(audit, transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void concurrentSameVersionRequestsHaveOneWinner() throws Exception {
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> call = () -> {
                start.await();
                return mvc.perform(request(form(), "\"7\"", true)).andReturn().getResponse().getStatus();
            };
            var first = executor.submit(call);
            var second = executor.submit(call);
            start.countDown();
            assertThat(java.util.List.of(first.get(30, java.util.concurrent.TimeUnit.SECONDS),
                second.get(30, java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
        }
        verify(transport).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void clearingStoredEmptyOptionalValuesPersistsNullWithoutBusinessChange() throws Exception {
        jdbc.update("UPDATE parties SET title='', email_1='' WHERE party_id=9000000004");
        mvc.perform(request(unchangedForm(), "\"7\"", true)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.title").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT title IS NULL AND email_1 IS NULL AND last_changed_date IS NULL "
            + "FROM parties WHERE party_id=9000000004", Boolean.class)).isTrue();
        verifyNoInteractions(transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void permissionInAnotherUnitCannotAmendStoredAccount() throws Exception {
        mvc.perform(patch(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 2,
            MaintenancePermission.ACCOUNT_MAINTENANCE))).header("If-Match", "\"7\"")
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(form())))
            .andExpect(status().isForbidden());
        unchanged();
        verifyNoInteractions(audit, transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void rejectsForeignAliasAndRetainedSequenceChange() throws Exception {
        var body = unchangedForm();
        var alias = (ObjectNode) body.path("applicantDetails").path("party_details")
            .path("individual_details").path("aliases").get(0);
        alias.put("alias_id", "9000000009");
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isBadRequest());
        alias.put("alias_id", "9000000005").put("sequence_number", 1);
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isBadRequest());
        unchanged();
        verifyNoInteractions(audit, transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void sharedPartyAndAliasesCannotBeChangedThroughOneAccount() throws Exception {
        sharedAccount(null);
        mvc.perform(request(form(), "\"7\"", true)).andExpect(status().isConflict());
        var aliasesOnly = unchangedForm();
        ((ObjectNode) aliasesOnly.path("applicantDetails").path("party_details").path("individual_details"))
            .putArray("aliases");
        mvc.perform(request(aliasesOnly, "\"7\"", true)).andExpect(status().isConflict());
        unchanged();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aliases WHERE party_id=9000000004", Integer.class))
            .isEqualTo(1);
        verifyNoInteractions(audit, transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void sharedContactCannotBeChangedButCanBeUnlinkedWithoutChangingItsOtherAccount() throws Exception {
        jdbc.update("INSERT INTO third_party_contact (third_party_contact_id,name_organisation,relationship,"
            + "address_line_1,country) VALUES (9000000006,'Synthetic contact','Synthetic relationship',"
            + "'Synthetic address',5000000301)");
        jdbc.update("UPDATE creditor_accounts SET third_party_contact_id=9000000006 "
            + "WHERE creditor_account_id=9000000003");
        sharedAccount(9000000006L);
        var body = unchangedForm();
        var contact = ((ObjectNode) body.path("applicantDetails")).putObject("third_party_details");
        contact.put("third_party_name", "Changed contact").put("third_party_relationship", "Synthetic relationship");
        contact.putObject("third_party_address").put("address_line_1", "Synthetic address")
            .put("country", "5000000301");
        mvc.perform(request(body, "\"7\"", true)).andExpect(status().isConflict());
        unchanged();
        verifyNoInteractions(audit, transport);
        mvc.perform(request(unchangedForm(), "\"7\"", true)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT name_organisation FROM third_party_contact "
            + "WHERE third_party_contact_id=9000000006", String.class)).isEqualTo("Synthetic contact");
        assertThat(jdbc.queryForObject("SELECT third_party_contact_id FROM creditor_accounts "
            + "WHERE creditor_account_id=9000000007", Long.class)).isEqualTo(9000000006L);
        assertThat(jdbc.queryForObject("SELECT version_number FROM creditor_accounts "
            + "WHERE creditor_account_id=9000000007", Long.class)).isEqualTo(3L);
    }

    private void sharedAccount(Long contactId) {
        jdbc.update("INSERT INTO business_units (business_unit_id,business_unit_code,business_unit_name,"
            + "business_unit_type,welsh_language) VALUES (2,'ZD02','Synthetic other unit','Area',false)");
        jdbc.update("INSERT INTO creditor_accounts (creditor_account_id,business_unit_id,account_number,"
            + "creditor_account_type,minor_creditor_party_id,third_party_contact_id,from_suspense,hold_payout,"
            + "pay_by_bacs,version_number) VALUES (9000000007,2,'SYNTH-OTHER','MN',9000000004,?,false,false,false,3)",
            contactId);
    }

    private static ObjectNode unchangedForm() {
        var body = form();
        var individual = (ObjectNode) body.path("applicantDetails").path("party_details").path("individual_details");
        individual.put("forenames", "Synthetic");
        individual.putArray("aliases").addObject().put("alias_id", "9000000005").put("sequence_number", 2)
            .put("forenames", "Synthetic").put("surname", "Alias");
        return body;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(
        ObjectNode body, String version, boolean permitted
    ) {
        return patch(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            permitted ? new MaintenancePermission[] {MaintenancePermission.ACCOUNT_MAINTENANCE}
                : new MaintenancePermission[0])))
            .header("If-Match", version).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(body));
    }

    private void unchanged() {
        assertThat(jdbc.queryForObject("SELECT forenames FROM parties WHERE party_id=9000000004", String.class))
            .isEqualTo("Synthetic");
        assertThat(jdbc.queryForObject("SELECT version_number FROM creditor_accounts "
            + "WHERE creditor_account_id=9000000003",
            Long.class)).isEqualTo(7L);
    }

    private static ObjectNode form() {
        return (ObjectNode) JSON.readTree("""
            {"applicantDetails":{"party_details":{"organisation":false,"individual_details":{
            "forenames":"Changed","surname":"Applicant","aliases":[]}},
            "address":{"address_line_1":"Synthetic address","country":"5000000301"}}}
            """);
    }
}
