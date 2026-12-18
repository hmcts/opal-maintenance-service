package uk.gov.hmcts.opal.controllers.advice;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import uk.gov.hmcts.opal.common.controllers.advice.OpalGlobalExceptionHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RespondentAccountReadExceptionHandlerTest {

    @Mock
    private OpalGlobalExceptionHandler sharedHandler;

    @InjectMocks
    private RespondentAccountReadExceptionHandler handler;

    @ParameterizedTest
    @CsvSource({
        "GET,/respondent-accounts/123/at-a-glance,''",
        "HEAD,/respondent-accounts/123/at-a-glance,''",
        "GET,/maintenance/respondent-accounts/123/at-a-glance,/maintenance",
        "HEAD,/maintenance/respondent-accounts/123/at-a-glance,/maintenance",
        "GET,/respondent-accounts/123/header-summary,''",
        "HEAD,/respondent-accounts/123/header-summary,''",
        "GET,/maintenance/respondent-accounts/123/header-summary,/maintenance",
        "HEAD,/maintenance/respondent-accounts/123/header-summary,/maintenance",
        "GET,/respondent-accounts/123/respondent-account-party,''",
        "HEAD,/respondent-accounts/123/respondent-account-party,''",
        "GET,/maintenance/respondent-accounts/123/respondent-account-party,/maintenance",
        "HEAD,/maintenance/respondent-accounts/123/respondent-account-party,/maintenance"
    })
    void supportedReadsReturnSafeNotAcceptableProblem(String method, String path, String contextPath) {
        var request = new MockHttpServletRequest(method, path);
        request.setContextPath(contextPath);
        var exception = new HttpMediaTypeNotAcceptableException("SYNTHETIC_PRIVATE_MEDIA_VALUE");

        var response = handler.handleHttpMediaTypeNotAcceptableException(exception, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo(406);
        assertThat(response.getBody().getTitle()).isEqualTo("Not Acceptable");
        assertThat(response.getBody().getDetail())
            .isEqualTo("The requested media type cannot be produced by the server")
            .doesNotContain("SYNTHETIC_PRIVATE_MEDIA_VALUE");
        verifyNoInteractions(sharedHandler);
    }

    @ParameterizedTest
    @CsvSource({
        "GET,/respondent-accounts/123/respondent-account-party/extra",
        "GET,/respondent-accounts/123/respondent-account-party/",
        "GET,/respondent-accounts/123/respondent-account-parties/456",
        "GET,/respondent-accounts/respondent-account-party",
        "GET,/other/123/respondent-account-party",
        "GET,/respondent-accounts/123/party",
        "GET,/respondent-accounts/123/header-summary/extra",
        "GET,/respondent-accounts/123/header-summary/",
        "GET,/respondent-accounts/header-summary",
        "GET,/other/123/header-summary",
        "GET,/respondent-accounts/123/at-a-glance/extra",
        "GET,/respondent-accounts/123/at-a-glance/",
        "GET,/respondent-accounts/at-a-glance",
        "GET,/other/123/at-a-glance",
        "GET,/draft-casefiles/123",
        "GET,/results",
        "POST,/respondent-accounts/123/at-a-glance",
        "PUT,/respondent-accounts/123/at-a-glance",
        "PATCH,/respondent-accounts/123/at-a-glance",
        "DELETE,/respondent-accounts/123/at-a-glance",
        "OPTIONS,/respondent-accounts/123/at-a-glance",
        "POST,/respondent-accounts/123/header-summary",
        "PUT,/respondent-accounts/123/header-summary",
        "PATCH,/respondent-accounts/123/header-summary",
        "DELETE,/respondent-accounts/123/header-summary",
        "OPTIONS,/respondent-accounts/123/header-summary",
        "POST,/respondent-accounts/123/respondent-account-party",
        "PUT,/respondent-accounts/123/respondent-account-party",
        "PATCH,/respondent-accounts/123/respondent-account-party",
        "DELETE,/respondent-accounts/123/respondent-account-party",
        "OPTIONS,/respondent-accounts/123/respondent-account-party"
    })
    void otherRoutesAndMethodsRetainTheSharedResponse(String method, String path) {
        var request = new MockHttpServletRequest(method, path);
        var exception = new HttpMediaTypeNotAcceptableException("Unsupported response format");
        ResponseEntity<ProblemDetail> sharedResponse = ResponseEntity.badRequest().build();
        when(sharedHandler.handleHttpMediaTypeNotAcceptableException(exception)).thenReturn(sharedResponse);

        assertThat(handler.handleHttpMediaTypeNotAcceptableException(exception, request)).isSameAs(sharedResponse);

        verify(sharedHandler).handleHttpMediaTypeNotAcceptableException(exception);
    }
}
