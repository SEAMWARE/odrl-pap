package org.fiware.odrl.mapping;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.inject.Instance;
import org.fiware.odrl.jsonld.EvaluationContext;
import org.fiware.odrl.rego.RegoMethod;
import org.fiware.odrl.verification.TypeVerifier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that the mapper emits the JSON-mode rego-method of an entry in {@link EvaluationContext#JSON} and the
 * default rego-method otherwise.
 */
public class EvaluationContextMappingTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TEST_PACKAGE_NAME = "test.policy";

    private static final String OVERRIDDEN_OPERAND = "test:overridden";
    private static final String DEFAULT_ONLY_OPERAND = "test:defaultOnly";
    private static final String PARAMETERIZED_OPERAND = "test:parameterized";
    private static final String PATH = "$.a.b";

    private static final String HTTP_METHOD = "test_lo.http_value(helper.http_part)";
    private static final String JSON_METHOD = "test_lo.json_value(generic.payload)";
    private static final String DEFAULT_ONLY_METHOD = "test_lo.default_value(helper.http_part)";
    private static final String HTTP_PATH_METHOD = "test_lo.http_path(helper.http_part.body, \"$.a.b\")";
    private static final String JSON_PATH_METHOD = "test_lo.json_path(generic.payload, \"$.a.b\")";

    /** Test vocabulary with an overridden, a default-only and a parameterized, overridden leftOperand. */
    private static final String TEST_MAPPING = """
            {
              "leftOperand": {
                "test": {
                  "overridden": {
                    "regoPackage": "test.leftOperand as test_lo",
                    "regoMethod": "test_lo.http_value(helper.http_part)",
                    "jsonRegoMethod": "test_lo.json_value(generic.payload)",
                    "description": "Overridden in JSON mode."
                  },
                  "defaultOnly": {
                    "regoPackage": "test.leftOperand as test_lo",
                    "regoMethod": "test_lo.default_value(helper.http_part)",
                    "description": "Same method in both modes."
                  },
                  "parameterized": {
                    "regoPackage": "test.leftOperand as test_lo",
                    "regoMethod": "test_lo.http_path(helper.http_part.body, %s)",
                    "jsonRegoMethod": "test_lo.json_path(generic.payload, %s)",
                    "parameterPattern": "^\\\\$(\\\\.[A-Za-z0-9_]+)+$",
                    "description": "Parameterized, overridden in JSON mode."
                  }
                }
              }
            }
            """;

    private static MappingConfiguration mappingConfiguration;

    @BeforeAll
    static void loadMappingConfiguration() throws Exception {
        try (InputStream is = EvaluationContextMappingTest.class.getClassLoader().getResourceAsStream("mapping.json")) {
            assertNotNull(is, "mapping.json should be on the classpath");
            mappingConfiguration = OBJECT_MAPPER.readValue(is, MappingConfiguration.class);
        }
        mappingConfiguration.deepMerge(OBJECT_MAPPER.readValue(TEST_MAPPING, MappingConfiguration.class));
    }

    @ParameterizedTest(name = "{0} in {1}")
    @MethodSource("contextMappings")
    @DisplayName("The mapper emits the rego-method configured for the evaluation context.")
    void mapsForContext(String leftOperand, EvaluationContext context, String expected, String unexpected) {
        MappingResult result = createMapper().mapOdrl(createPolicy(Map.of("odrl:leftOperand", leftOperand)), context);

        assertFalse(result.isFailed(), "The mapping should not fail: " + result.getFailureReasons());
        String rego = result.getRego(TEST_PACKAGE_NAME);
        assertTrue(rego.contains(expected), String.format("The rego should contain `%s`, but was: %s", expected, rego));
        if (unexpected != null) {
            assertFalse(rego.contains(unexpected),
                    String.format("The rego should not contain `%s`, but was: %s", unexpected, rego));
        }
    }

    static Stream<Arguments> contextMappings() {
        return Stream.of(
                Arguments.of(OVERRIDDEN_OPERAND, EvaluationContext.JSON, JSON_METHOD, HTTP_METHOD),
                Arguments.of(OVERRIDDEN_OPERAND, EvaluationContext.HTTP, HTTP_METHOD, JSON_METHOD),
                Arguments.of(DEFAULT_ONLY_OPERAND, EvaluationContext.JSON, DEFAULT_ONLY_METHOD, null),
                Arguments.of(DEFAULT_ONLY_OPERAND, EvaluationContext.HTTP, DEFAULT_ONLY_METHOD, null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("parameterizedContextMappings")
    @DisplayName("A parameterized override is filled and validated like the default rego-method.")
    void mapsParameterizedForContext(EvaluationContext context, String path, String expected) {
        MappingResult result = createMapper().mapOdrl(createPolicy(Map.of(PARAMETERIZED_OPERAND, path)), context);

        if (expected == null) {
            assertTrue(result.isFailed(), "A parameter violating the pattern should fail the mapping.");
            return;
        }
        assertFalse(result.isFailed(), "The mapping should not fail: " + result.getFailureReasons());
        String rego = result.getRego(TEST_PACKAGE_NAME);
        assertTrue(rego.contains(expected), String.format("The rego should contain `%s`, but was: %s", expected, rego));
    }

    static Stream<Arguments> parameterizedContextMappings() {
        return Stream.of(
                Arguments.of(EvaluationContext.JSON, PATH, JSON_PATH_METHOD),
                Arguments.of(EvaluationContext.HTTP, PATH, HTTP_PATH_METHOD),
                Arguments.of(EvaluationContext.JSON, "not a path", null),
                Arguments.of(EvaluationContext.HTTP, "not a path", null));
    }

    @Test
    @DisplayName("mapOdrl without a context maps for HTTP.")
    void mapsForHttpByDefault() {
        String rego = createMapper().mapOdrl(createPolicy(Map.of("odrl:leftOperand", OVERRIDDEN_OPERAND)))
                .getRego(TEST_PACKAGE_NAME);
        assertTrue(rego.contains(HTTP_METHOD), "The rego should use the default rego-method: " + rego);
    }

    @Test
    @DisplayName("A mapping without a JSON-mode rego-method serializes without the field.")
    void omitsMissingJsonRegoMethod() throws Exception {
        String json = OBJECT_MAPPER.writeValueAsString(new RegoMethod("pkg as p", "p.fn", "description"));
        assertFalse(json.contains("jsonRegoMethod"), "The field should be omitted: " + json);
    }

    private static Map<String, Object> createPolicy(Map<String, Object> leftOperandFragment) {
        Map<String, Object> constraint = new LinkedHashMap<>();
        constraint.put("@type", "odrl:Constraint");
        constraint.putAll(leftOperandFragment);
        constraint.put("odrl:operator", Map.of("@id", "odrl:eq"));
        constraint.put("odrl:rightOperand", "3");

        Map<String, Object> permission = new LinkedHashMap<>();
        permission.put("odrl:assignee", Map.of("@id", "vc:any"));
        permission.put("odrl:action", Map.of("@id", "odrl:use"));
        permission.put("odrl:target", Map.of(
                "@type", "odrl:AssetCollection",
                "odrl:source", "urn:asset",
                "odrl:refinement", List.of(constraint)));

        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("@type", "odrl:Policy");
        policy.put("odrl:uid", "urn:test:policy:context");
        policy.put("odrl:permission", permission);
        return policy;
    }

    @SuppressWarnings("unchecked")
    private OdrlMapper createMapper() {
        Instance<TypeVerifier> typeVerifiers = Mockito.mock(Instance.class);
        Mockito.when(typeVerifiers.stream()).thenReturn(Stream.empty());

        return new OdrlMapper(OBJECT_MAPPER, mappingConfiguration, typeVerifiers,
                new LeftOperandMapper(OBJECT_MAPPER, mappingConfiguration),
                new ConstraintMapper(OBJECT_MAPPER, mappingConfiguration),
                new OperatorMapper(OBJECT_MAPPER, mappingConfiguration),
                new RightOperandMapper(OBJECT_MAPPER, mappingConfiguration));
    }
}
