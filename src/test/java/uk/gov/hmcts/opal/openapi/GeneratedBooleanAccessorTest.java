package uk.gov.hmcts.opal.openapi;

import jakarta.validation.Validation;
import jakarta.validation.constraints.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.generated.model.CasefileOrderDetails;
import uk.gov.hmcts.opal.generated.model.CountryReferenceDataItem;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderPartyDetails;
import uk.gov.hmcts.opal.generated.model.PartyDetails;
import uk.gov.hmcts.opal.generated.model.ProblemDetail;

import java.beans.Introspector;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class GeneratedBooleanAccessorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @ParameterizedTest
    @MethodSource("booleanProperties")
    void isGettersPreserveJsonBindingAndRequiredValueValidation(
        Class<?> modelType, String suffix, String jsonName, boolean required
    ) throws Exception {
        var getter = modelType.getMethod("is" + suffix);
        var setter = modelType.getMethod("set" + suffix, Boolean.class);
        assertThat(getter.getReturnType()).isEqualTo(Boolean.class);

        for (boolean value : new boolean[] {true, false}) {
            var model = modelType.getConstructor().newInstance();
            setter.invoke(model, value);
            var json = JSON.valueToTree(model);

            assertThat(json.get(jsonName).asBoolean()).isEqualTo(value);
            assertThat(json.has("is_" + jsonName)).isFalse();
            assertThat(getter.invoke(JSON.treeToValue(json, modelType))).isEqualTo(value);
        }

        if (required) {
            try (var factory = Validation.buildDefaultValidatorFactory()) {
                var violations = factory.getValidator()
                    .validateValue(modelType, Introspector.decapitalize(suffix), null);
                assertThat(violations).anySatisfy(violation ->
                    assertThat(violation.getConstraintDescriptor().getAnnotation()).isInstanceOf(NotNull.class));
            }
        }
    }

    @Test
    void optionalBoxedBooleanRetainsNullWhenOmittedOrExplicitlyNull() {
        for (String body : new String[] {"{}", "{\"interest_flag\":null}"}) {
            var value = JSON.readValue(body, CasefileOrderDetails.class);
            assertThat(value.isInterestFlag()).isNull();
            assertThat(JSON.treeToValue(JSON.valueToTree(value), CasefileOrderDetails.class).isInterestFlag()).isNull();
        }
    }

    private static Stream<Arguments> booleanProperties() {
        return Stream.of(
            Arguments.of(MinorCreditorAccountHeaderPartyDetails.class, "Organisation", "organisation", true),
            Arguments.of(PartyDetails.class, "Organisation", "organisation", true),
            Arguments.of(CountryReferenceDataItem.class, "Active", "active", true),
            Arguments.of(ProblemDetail.class, "Retriable", "retriable", false));
    }
}
