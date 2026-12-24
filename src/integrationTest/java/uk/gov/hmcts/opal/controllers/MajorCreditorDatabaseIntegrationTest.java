package uk.gov.hmcts.opal.controllers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.AFTER_TEST_METHOD;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.BEFORE_TEST_METHOD;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.repository.MajorCreditorRepository;
import uk.gov.hmcts.opal.support.DraftCasefileSqlCaptureConfiguration;
import uk.gov.hmcts.opal.support.DraftCasefileSqlCaptureConfiguration.StatementCapture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

@AutoConfigureMockMvc
@Import(DraftCasefileSqlCaptureConfiguration.class)
@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "management.health.redis.enabled=false",
    "opal.redis.enabled=false",
    "spring.jpa.open-in-view=false"
})
@DirtiesContext(classMode = AFTER_CLASS)
@Sql(scripts = "/db/major-creditor-controller-fixtures.sql", executionPhase = BEFORE_TEST_METHOD)
@Sql(scripts = "/db/major-creditor-controller-cleanup.sql", executionPhase = AFTER_TEST_METHOD)
@DisplayName("PO-10254 GET /major-creditors database integration")
class MajorCreditorDatabaseIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MajorCreditorRepository repository;

    @Autowired
    private StatementCapture capture;

    @BeforeEach
    @AfterEach
    void clearMajorCreditorCache() {
        Cache cache = cacheManager.getCache("majorCreditorReferenceDataCache");
        if (cache != null) {
            cache.clear();
        }
    }

    static Stream<Arguments> filterCases() {
        return Stream.of(
            Arguments.of(null, null, List.of(5000000001L, 5000000002L, 5000000003L, 5000000004L, 5000000005L)),
            Arguments.of(null, true, List.of(5000000001L, 5000000002L, 5000000004L)),
            Arguments.of(null, false, List.of(5000000003L, 5000000005L)),
            Arguments.of(true, null, List.of(5000000001L, 5000000002L, 5000000003L)),
            Arguments.of(true, true, List.of(5000000001L, 5000000002L)),
            Arguments.of(true, false, List.of(5000000003L)),
            Arguments.of(false, null, List.of(5000000004L, 5000000005L)),
            Arguments.of(false, true, List.of(5000000004L)),
            Arguments.of(false, false, List.of(5000000005L))
        );
    }

    @ParameterizedTest(name = "central_authority={0}, active={1}")
    @MethodSource("filterCases")
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void filtersWithinBusinessUnitAndOrdersByNameThenId(
        Boolean centralAuthority, Boolean active, List<Long> expectedIds
    ) throws Exception {
        JsonNode response = performRequest(31001, centralAuthority, active);

        assertThat(response.size()).isEqualTo(2);
        assertThat(response.path("count").intValue()).isEqualTo(expectedIds.size());
        assertThat(response.path("refData").isArray()).isTrue();
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : response.path("refData")) {
            ids.add(item.path("major_creditor_id").longValue());
            assertThat(item.path("business_unit_id").intValue()).isEqualTo(31001);
            assertThat(item.size()).isEqualTo(18);
        }
        assertThat(ids).containsExactlyElementsOf(expectedIds);
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void returnsAllFieldsIncludingInactiveCountryWithoutOpenSessionInView() throws Exception {
        JsonNode item = performRequest(31001, true, true).path("refData").get(0);

        assertThat(item).isEqualTo(objectMapper.readTree("""
            {
              "major_creditor_id": 5000000001,
              "creditor_account_id": null,
              "account_number": null,
              "business_unit_id": 31001,
              "major_creditor_code": "T001",
              "name": "Alpha Shared",
              "address_line_1": "Synthetic address 1",
              "address_line_2": "Synthetic line 2",
              "address_line_3": "Synthetic line 3",
              "address_line_4": "Synthetic line 4",
              "address_line_5": "Synthetic line 5",
              "postcode": "ZZ1 1ZZ",
              "country_id": 5000000101,
              "country_name": "Synthetic Country",
              "contact_name": "Synthetic Contact",
              "contact_email": "synthetic@example.invalid",
              "active": true,
              "central_authority": true
            }
            """));
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void keepsCreditorWithoutCountryAndEmitsExplicitNullProperties() throws Exception {
        JsonNode item = performRequest(31001, true, true).path("refData").get(1);

        assertThat(item.path("major_creditor_id").longValue()).isEqualTo(5000000002L);
        for (String property : List.of("address_line_2", "address_line_3", "address_line_4", "address_line_5",
                                      "postcode", "country_id", "country_name", "contact_name", "contact_email")) {
            assertThat(item.has(property)).as(property + " is present").isTrue();
            assertThat(item.get(property).isNull()).as(property + " is null").isTrue();
        }
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void mapsBigintSmallintAndHundredCharacterNameWithoutTruncation() throws Exception {
        var creditor = repository.findById(5000000005L).orElseThrow();
        assertThat(creditor.getMajorCreditorId()).isEqualTo(5000000005L);
        assertThat(creditor.getBusinessUnitId()).isEqualTo((short) 31001);
        assertThat(creditor.getName()).isEqualTo("Z".repeat(100));
        assertThat(creditor.getActive()).isFalse();
        assertThat(creditor.getCentralAuthority()).isFalse();
        JsonNode item = performRequest(31001, false, false).path("refData").get(0);
        assertThat(item.path("name").textValue()).isEqualTo("Z".repeat(100));
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void cacheDoesNotLeakRowsBetweenBusinessUnits() throws Exception {
        performRequest(31001, true, true);
        JsonNode response = performRequest(31002, true, true);
        assertThat(response.path("count").intValue()).isEqualTo(1);
        assertThat(response.path("refData").get(0).path("major_creditor_id").longValue()).isEqualTo(5000000006L);
        assertThat(response.path("refData").get(0).path("business_unit_id").intValue()).isEqualTo(31002);
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void returnsEmptyResponseForExistingUnitWithoutCreditors() throws Exception {
        assertEmptyResponse(performRequest(31003, null, null));
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void returnsEmptyResponseForUnknownUnit() throws Exception {
        assertEmptyResponse(performRequest(31004, null, null));
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void returnsEmptyResponseForFiltersWithoutMatches() throws Exception {
        assertEmptyResponse(performRequest(31002, false, false));
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void returnsEmptyResponseWhenCreditorTableIsEmpty() throws Exception {
        jdbcTemplate.update("DELETE FROM public.major_creditors WHERE major_creditor_id BETWEEN ? AND ?",
            5000000001L, 5000000006L);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM public.major_creditors", Integer.class)).isZero();
        assertEmptyResponse(performRequest(31001, null, null));
    }

    @Test
    @JiraStory("PO-12595")
    @JiraEpic("PO-6508")
    void returnsOnlySameUnitMjLinks() throws Exception {
        insertAccount(5000000201L, 31001, 5000000001L, "MJ");
        insertAccount(5000000202L, 31002, 5000000001L, "MJ");
        insertAccount(5000000203L, 31001, 5000000002L, "CF");
        insertAccount(5000000204L, 31002, 5000000002L, "MJ");

        JsonNode items = performRequest(31001, true, true).path("refData");
        assertThat(items.size()).isEqualTo(2);
        assertThat(items.get(0).path("creditor_account_id").longValue()).isEqualTo(5000000201L);
        assertThat(items.get(0).path("account_number").textValue()).isEqualTo("TEST5000000201");
        assertThat(items.get(1).path("creditor_account_id").isNull()).isTrue();
        assertThat(items.get(1).path("account_number").isNull()).isTrue();
    }

    @Test
    @JiraStory("PO-12595")
    @JiraEpic("PO-6508")
    void rejectsDuplicateLinksThenAllowsCorrectedRetry() throws Exception {
        insertAccount(5000000201L, 31001, 5000000001L, "MJ");
        insertAccount(5000000202L, 31001, 5000000001L, "MJ");
        assertThat(performRequest(31001, false, true).path("count").intValue()).isEqualTo(1);
        mockMvc.perform(get("/major-creditors").param("business_unit_id", "31001").with(user("test-user")))
            .andExpect(status().isInternalServerError())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail").value("An unexpected error occurred while processing your request"))
            .andExpect(jsonPath("$.refData").doesNotExist())
            .andExpect(jsonPath("$.trace").doesNotExist());

        jdbcTemplate.update("DELETE FROM public.creditor_accounts WHERE creditor_account_id = ?", 5000000202L);
        assertThat(performRequest(31001, null, null).path("refData").get(0).path("creditor_account_id").longValue())
            .isEqualTo(5000000201L);
    }

    @Test
    @JiraStory("PO-12595")
    @JiraEpic("PO-6508")
    void usesOneSelectForOneOrManyRowsAndNoneOnCacheHits() throws Exception {
        jdbcTemplate.update("""
            INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
            VALUES (5000000102, 31002, 'Second Country', '2000-01-01', true)
            """);
        jdbcTemplate.update("UPDATE public.major_creditors SET country_id = ? WHERE major_creditor_id = ?",
            5000000102L, 5000000004L);
        insertAccount(5000000201L, 31001, 5000000001L, "MJ");

        capture.clear();
        repository.findById(5000000002L).orElseThrow();
        assertThat(capture.selects()).hasSize(1);

        JsonNode single = coldAndWarmRequest(false, true);
        assertThat(single.size()).isOne();
        assertThat(single.get(0).path("country_name").asText()).isEqualTo("Second Country");

        JsonNode all = coldAndWarmRequest(null, null);
        assertThat(all.size()).isEqualTo(5);
        assertThat(all.get(0).path("country_name").asText()).isEqualTo("Synthetic Country");
        assertThat(all.get(0).path("creditor_account_id").longValue()).isEqualTo(5000000201L);
        assertThat(all.get(1).path("country_name").isNull()).isTrue();
        assertThat(all.get(1).path("creditor_account_id").isNull()).isTrue();
        assertThat(all.get(3).path("country_name").asText()).isEqualTo("Second Country");
    }

    private JsonNode coldAndWarmRequest(Boolean centralAuthority, Boolean active) throws Exception {
        capture.clear();
        JsonNode first = performRequest(31001, centralAuthority, active);
        assertThat(capture.selects()).hasSize(1);
        capture.clear();
        assertThat(performRequest(31001, centralAuthority, active)).isEqualTo(first);
        assertThat(capture.selects()).isEmpty();
        return first.path("refData");
    }

    @Test
    @JiraStory("PO-12595")
    @JiraEpic("PO-6508")
    void refreshesPublishedLinkAfterLocalEviction() throws Exception {
        JsonNode first = performRequest(31001, null, null);
        assertThat(first.path("refData").get(0).path("creditor_account_id").isNull()).isTrue();
        insertAccount(5000000201L, 31001, 5000000001L, "MJ");
        assertThat(performRequest(31001, null, null)).isEqualTo(first);
        cacheManager.getCache("majorCreditorReferenceDataCache").evict("31001_noFilter_noFilter");
        assertThat(performRequest(31001, null, null).path("refData").get(0).path("creditor_account_id").longValue())
            .isEqualTo(5000000201L);
    }

    private void insertAccount(long id, int unit, long reference, String type) {
        jdbcTemplate.update("""
            INSERT INTO public.creditor_accounts
                (creditor_account_id, business_unit_id, account_number, creditor_account_type,
                 major_creditor_id, from_suspense, hold_payout, pay_by_bacs)
            VALUES (?, ?, ?, CAST(? AS public.t_creditor_account_type_enum), ?, false, false, false)
            """, id, unit, "TEST" + id, type, reference);
    }

    private JsonNode performRequest(int businessUnitId, Boolean centralAuthority, Boolean active) throws Exception {
        MockHttpServletRequestBuilder request = get("/major-creditors")
            .param("business_unit_id", Integer.toString(businessUnitId)).with(user("test-user"));
        if (centralAuthority != null) {
            request.param("central_authority", centralAuthority.toString());
        }
        if (active != null) {
            request.param("active", active.toString());
        }
        String responseBody = mockMvc.perform(request)
            .andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(responseBody);
    }

    private void assertEmptyResponse(JsonNode response) {
        assertThat(response).isEqualTo(objectMapper.createObjectNode()
            .put("count", 0).set("refData", objectMapper.createArrayNode()));
    }
}
