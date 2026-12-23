package uk.gov.hmcts.opal.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.opal.entity.CreditorAccountType.MJ;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.redis.testcontainers.RedisContainer;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.entity.CountryEntity;
import uk.gov.hmcts.opal.entity.MajorCreditorEntity;
import uk.gov.hmcts.opal.entity.MaintenanceApplicationEntity;
import uk.gov.hmcts.opal.entity.ResultEntity;
import uk.gov.hmcts.opal.repository.CountryRepository;
import uk.gov.hmcts.opal.repository.MajorCreditorRepository;
import uk.gov.hmcts.opal.repository.MajorCreditorWithAccount;
import uk.gov.hmcts.opal.repository.MaintenanceApplicationRepository;
import uk.gov.hmcts.opal.repository.ResultRepository;
import uk.gov.hmcts.opal.service.CountryService;
import uk.gov.hmcts.opal.service.MajorCreditorService;
import uk.gov.hmcts.opal.service.MaintenanceApplicationService;
import uk.gov.hmcts.opal.service.ResultService;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

@Testcontainers
@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.ttl-duration=8H",
    "management.health.redis.enabled=true"
})
@DisplayName("Reference-data caches backed by Redis")
class RedisReferenceDataCacheIntegrationTest extends BaseIntegrationTest {

    private static final String COUNTRY_KEY = "countryReferenceDataCache::noFilter";
    private static final String MAJOR_CREDITOR_KEY = "majorCreditorReferenceDataCache::77_noFilter_true";
    private static final String RESULT_KEY = "resultReferenceDataCache::noFilter_true";

    @Container
    private static final RedisContainer REDIS =
        new RedisContainer(DockerImageName.parse("redis:6.2.6"));

    @Autowired
    private CacheManager cacheManager;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CountryService countryService;

    @Autowired
    private MajorCreditorService majorCreditorService;

    @Autowired
    private ResultService resultService;

    @MockitoBean
    private CountryRepository countryRepository;

    @MockitoBean
    private MajorCreditorRepository majorCreditorRepository;

    @MockitoBean
    private ResultRepository resultRepository;

    @Autowired
    private MaintenanceApplicationService maintenanceApplicationService;

    @MockitoBean
    private MaintenanceApplicationRepository maintenanceApplicationRepository;

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("opal.redis.enabled", () -> true);
        registry.add("spring.data.redis.url", REDIS::getRedisURI);
    }

    @BeforeEach
    void clearRedisAndRepositoryInvocations() {
        redisTemplate.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushDb();
            return null;
        });
        clearInvocations(countryRepository);
        clearInvocations(majorCreditorRepository);
        clearInvocations(resultRepository);
        clearInvocations(maintenanceApplicationRepository);
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void countryResponseRoundTripsThroughRedisWithFinesKeyAndTtl() {
        CountryEntity country = CountryEntity.builder()
            .countryId(101L)
            .cjsCode((short) 2001)
            .countryName("France")
            .dateUsedFrom(LocalDate.of(2000, 1, 1))
            .active(true)
            .build();
        when(countryRepository.findCountries(null)).thenReturn(List.of(country));

        final var first = countryService.getCountries(null);
        verify(countryRepository).findCountries(null);
        clearInvocations(countryRepository);

        var cached = countryService.getCountries(null);

        assertThat(cacheManager).isInstanceOf(RedisCacheManager.class);
        assertThat(cached).isEqualTo(first);
        assertThat(cached.getRefData()).hasSize(1);
        verifyNoInteractions(countryRepository);
        assertRedisEntryHasEightHourTtl(COUNTRY_KEY);
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void majorCreditorResponseRoundTripsThroughRedisWithFinesKeyAndTtl() {
        CountryEntity country = CountryEntity.builder()
            .countryId(101L)
            .countryName("France")
            .active(false)
            .build();
        MajorCreditorEntity creditor = MajorCreditorEntity.builder()
            .majorCreditorId(901L)
            .businessUnitId((short) 77)
            .majorCreditorCode("0123")
            .name("Example Creditor")
            .addressLine1("1 Example Street")
            .country(country)
            .active(true)
            .centralAuthority(false)
            .build();
        when(majorCreditorRepository.findMajorCreditors((short) 77, null, true, MJ))
            .thenReturn(List.of(new MajorCreditorWithAccount(creditor, 101L, "France", 5000000201L, "00201A")));

        final var first = majorCreditorService.getMajorCreditors((short) 77, null, true);
        verify(majorCreditorRepository).findMajorCreditors((short) 77, null, true, MJ);
        clearInvocations(majorCreditorRepository);

        var cached = majorCreditorService.getMajorCreditors((short) 77, null, true);

        assertThat(cacheManager).isInstanceOf(RedisCacheManager.class);
        assertThat(cached).isEqualTo(first);
        assertThat(cached.getRefData()).singleElement()
            .satisfies(item -> {
                assertThat(item.getCountryId()).isEqualTo(JsonNullable.of(101L));
                assertThat(item.getCountryName()).isEqualTo(JsonNullable.of("France"));
            });
        verifyNoInteractions(majorCreditorRepository);
        assertRedisEntryHasEightHourTtl(MAJOR_CREDITOR_KEY);
    }

    @Test
    @JiraStory("PO-12595")
    @JiraEpic("PO-6508")
    void refreshesOnlyEvictedMajorCreditorKey() {
        var creditor = MajorCreditorEntity.builder().majorCreditorId(901L).businessUnitId((short) 77).build();
        var unlinked = new MajorCreditorWithAccount(creditor, null, null, null, null);
        var linked = new MajorCreditorWithAccount(creditor, null, null, 8000000001L, "00001A");
        when(majorCreditorRepository.findMajorCreditors((short) 77, null, true, MJ))
            .thenReturn(List.of(unlinked)).thenReturn(List.of(linked));
        when(majorCreditorRepository.findMajorCreditors((short) 77, false, true, MJ))
            .thenReturn(List.of(unlinked));

        majorCreditorService.getMajorCreditors((short) 77, null, true);
        majorCreditorService.getMajorCreditors((short) 77, false, true);
        clearInvocations(majorCreditorRepository);
        var cached = majorCreditorService.getMajorCreditors((short) 77, null, true);
        assertThat(cached.getRefData().getFirst().getCreditorAccountId()).isEqualTo(JsonNullable.of(null));
        verifyNoInteractions(majorCreditorRepository);

        cacheManager.getCache("majorCreditorReferenceDataCache").evict("77_noFilter_true");
        var refreshed = majorCreditorService.getMajorCreditors((short) 77, null, true);
        assertThat(refreshed.getRefData().getFirst().getAccountNumber()).isEqualTo(JsonNullable.of("00001A"));
        assertThat(refreshed.getRefData().getFirst().getCreditorAccountId()).isEqualTo(JsonNullable.of(8000000001L));
        clearInvocations(majorCreditorRepository);
        assertThat(majorCreditorService.getMajorCreditors((short) 77, null, true)).isEqualTo(refreshed);
        assertThat(majorCreditorService.getMajorCreditors((short) 77, false, true)).isEqualTo(cached);
        verifyNoInteractions(majorCreditorRepository);
        assertRedisEntryHasEightHourTtl(MAJOR_CREDITOR_KEY);
    }

    @Test
    @JiraStory("PO-12595")
    @JiraEpic("PO-6508")
    void evictsLegacyPayloadBeforeServingRequiredNullableAccountId() throws Exception {
        var creditor = MajorCreditorEntity.builder().majorCreditorId(901L).businessUnitId((short) 77).build();
        when(majorCreditorRepository.findMajorCreditors((short) 77, null, true, MJ))
            .thenReturn(List.of(new MajorCreditorWithAccount(creditor, null, null, null, null)));
        majorCreditorService.getMajorCreditors((short) 77, null, true);
        clearInvocations(majorCreditorRepository);

        var json = new ObjectMapper();
        var payload = json.readTree(redisTemplate.opsForValue().get(MAJOR_CREDITOR_KEY));
        var item = (ObjectNode) payload.findParent("major_creditor_id");
        assertThat(item.remove("creditor_account_id")).isNotNull();
        assertThat(item.remove("account_number")).isNotNull();
        redisTemplate.opsForValue().set(MAJOR_CREDITOR_KEY, json.writeValueAsString(payload), Duration.ofHours(8));

        // Old writers must be drained before the rollout refresh. Undefined is not an explicit JSON null.
        var legacy = majorCreditorService.getMajorCreditors((short) 77, null, true);
        assertThat(legacy.getRefData().getFirst().getCreditorAccountId()).isEqualTo(JsonNullable.undefined());
        assertThat(legacy.getRefData().getFirst().getAccountNumber()).isEqualTo(JsonNullable.undefined());
        verifyNoInteractions(majorCreditorRepository);
        cacheManager.getCache("majorCreditorReferenceDataCache").evict("77_noFilter_true");

        for (int request = 0; request < 2; request++) {
            String body = mockMvc.perform(get("/major-creditors").param("business_unit_id", "77")
                    .param("active", "true").with(user("test-user")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            var reference = json.readTree(body).path("refData").get(0);
            assertThat(reference.path("creditor_account_id").isNull()).isTrue();
            assertThat(reference.path("account_number").isNull()).isTrue();
        }
        verify(majorCreditorRepository).findMajorCreditors((short) 77, null, true, MJ);
    }

    @Test
    @JiraStory("PO-10256")
    @JiraEpic("PO-6506")
    void resultResponseRoundTripsThroughRedisWithEightHourTtl() {
        when(resultRepository.findResults(null, true)).thenReturn(List.of(ResultEntity.builder()
            .resultId("ABC123").resultTitle("Example Result").orderTerm(true).active(true).build()));
        var first = resultService.getResults(null, true);
        verify(resultRepository).findResults(null, true);
        clearInvocations(resultRepository);
        var cached = resultService.getResults(null, true);
        assertThat(cached).isEqualTo(first);
        assertThat(cached.getRefData().getFirst().getResultTitle()).isEqualTo("Example Result");
        verifyNoInteractions(resultRepository);
        assertRedisEntryHasEightHourTtl(RESULT_KEY);
    }

    @Test
    @JiraStory("PO-10254")
    @JiraEpic("PO-6506")
    void reportsRedisAsHealthyThroughSpringBootAutoConfiguration() throws Exception {
        mockMvc.perform(get("/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.components.redis.status").value("UP"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"[]", "[{\"name\":\"reason\"}]"})
    @JiraStory("PO-10255")
    @JiraEpic("PO-6506")
    void detailResponseRoundTripsThroughRedis(String metadata) throws Exception {
        when(resultRepository.findById("ABC123")).thenReturn(Optional.of(ResultEntity.builder()
            .resultId("ABC123").resultTitle("Example").active(false).orderTerm(false)
            .resultParameters(metadata).build()));
        var first = resultService.getResult("ABC123");
        verify(resultRepository).findById("ABC123");
        clearInvocations(resultRepository);

        var cached = resultService.getResult("ABC123");
        assertThat(cached).isNotSameAs(first);
        assertThat(cached.getResultId()).isEqualTo("ABC123");
        assertThat(cached.getResultParameters().get()).isEqualTo(metadata);
        verifyNoInteractions(resultRepository);
        assertRedisEntryHasEightHourTtl("resultDetailCache::ABC123");

        String body = mockMvc.perform(get("/results/ABC123").with(user("test-user")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var json = new ObjectMapper().readTree(body);
        assertThat(json.size()).isEqualTo(3);
        assertThat(json.has("result_parameters")).isTrue();
        if (metadata == null) {
            assertThat(json.get("result_parameters").isNull()).isTrue();
        } else {
            assertThat(json.get("result_parameters").isTextual()).isTrue();
            assertThat(json.get("result_parameters").asText()).isEqualTo(metadata);
        }
        verifyNoInteractions(resultRepository);
    }

    @Test
    @JiraStory("PO-10253")
    @JiraEpic("PO-6506")
    void maintenanceApplicationsRoundTripThroughRedis() throws Exception {
        when(maintenanceApplicationRepository.findMaintenanceApplications("Create Casefile", true))
            .thenReturn(List.of(MaintenanceApplicationEntity.builder()
                .applicationId((short) 32001).applicationCode("APP00001").applicationTitle("Example")
                .applicationGroup("Create Casefile").active(true).build()));
        var first = maintenanceApplicationService.getMaintenanceApplications("Create Casefile", true);
        verify(maintenanceApplicationRepository).findMaintenanceApplications("Create Casefile", true);
        clearInvocations(maintenanceApplicationRepository);
        var cached = maintenanceApplicationService.getMaintenanceApplications("Create Casefile", true);
        assertThat(cached).isNotSameAs(first);
        assertThat(cached).isEqualTo(first);
        assertThat(cached.getRefData().getFirst().getApplicationId()).isEqualTo((short) 32001);
        verifyNoInteractions(maintenanceApplicationRepository);
        assertRedisEntryHasEightHourTtl("maintenanceApplicationReferenceDataCache::Create Casefile_true");
        mockMvc.perform(get("/maintenance-applications").param("application_group", "Create Casefile")
                .param("active", "true").with(user("test-user")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.count").value(1))
            .andExpect(jsonPath("$.refData[0].application_id").value(32001));
        verifyNoInteractions(maintenanceApplicationRepository);
    }

    private void assertRedisEntryHasEightHourTtl(String key) {
        assertThat(redisTemplate.hasKey(key)).isTrue();
        Long ttlSeconds = redisTemplate.getExpire(key, TimeUnit.SECONDS);
        assertThat(ttlSeconds).isBetween(
            Duration.ofHours(7).toSeconds(),
            Duration.ofHours(8).toSeconds()
        );
    }
}
