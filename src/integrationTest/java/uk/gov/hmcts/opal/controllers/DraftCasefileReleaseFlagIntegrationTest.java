package uk.gov.hmcts.opal.controllers;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.service.DraftCasefileService;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.io.IOException;
import java.util.stream.Stream;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.CHECK_VALIDATE_DRAFT_CASEFILES;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.CREATE_MANAGE_DRAFT_CASEFILES;

@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false",
    "management.health.redis.enabled=false",
    "RELEASE_1C_RM_CREATE_CASE_FILES_ENABLED=false"
})
class DraftCasefileReleaseFlagIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DraftCasefileService service;

    static Stream<MockHttpServletRequestBuilder> endpoints() throws IOException {
        String collection = "/draft-casefiles";
        String item = collection + "/1";
        String create = DraftCasefileHttpFixture.requestBody();
        ObjectNode replace = (ObjectNode) JsonMapper.builder().build().readTree(create);
        replace.remove("casefile_type");
        return Stream.of(
            post(collection).content(create),
            get(collection).param("business_unit_id", "1"),
            get(item),
            put(item).header("If-Match", "\"1\"").content(replace.toString()),
            patch(item).header("If-Match", "\"1\"").content("""
                {"business_unit_id":1,"casefile_status":"PUBLISHING_PENDING"}
                """)
        );
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    @JiraStory("PO-10252")
    @JiraEpic("PO-6506")
    void disabledReleaseBlocksAuthorisedRequest(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON)
                .with(authentication(DraftCasefileHttpFixture.token((short) 1,
                    CREATE_MANAGE_DRAFT_CASEFILES, CHECK_VALIDATE_DRAFT_CASEFILES))))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.title").value("Feature Disabled"));
        verifyNoInteractions(service);
    }
}
