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

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    private static final String ID_KEY = "@id";
    private static final String UID_KEY = "odrl:uid";
    private static final String POLICY_UID = "urn:test:policy:context";
    private static final String TARGET_ID = "urn:test:target";
    private static final String ASSIGNEE_ID = "did:web:test.example.org";
    /** Vocabulary keys of the parameterized mapping rows that are actions rather than left operands. */
    private static final List<String> ACTION_KEYS = List.of(
            "odrl:read", "odrl:modify", "odrl:delete", "odrl:use", "dome-op:read", "dome-op:modify",
            "dome-op:write", "dome-op:create", "tmf:create");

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

    @ParameterizedTest(name = "{0} in {1}")
    @MethodSource("vocabularyContextMappings")
    @DisplayName("Actions and entity operands of the shipped vocabulary map to their JSON-mode rego-method.")
    void mapsVocabularyForContext(String key, EvaluationContext context, String expected, String unexpected) {
        Map<String, Object> policy = ACTION_KEYS.contains(key)
                ? createActionPolicy(key)
                : createPolicy(Map.of("odrl:leftOperand", key));
        MappingResult result = createMapper().mapOdrl(policy, context);

        assertFalse(result.isFailed(), "The mapping should not fail: " + result.getFailureReasons());
        String rego = result.getRego(TEST_PACKAGE_NAME);
        assertTrue(rego.contains(expected), String.format("The rego should contain `%s`, but was: %s", expected, rego));
        assertFalse(rego.contains(unexpected),
                String.format("The rego should not contain `%s`, but was: %s", unexpected, rego));
    }

    static Stream<Arguments> vocabularyContextMappings() {
        return Stream.of(
                Arguments.of("odrl:read", "odrl_action.is_read(helper.http_part)",
                        "odrl_action.is_read_from_payload(generic.payload)"),
                Arguments.of("odrl:modify", "odrl_action.is_modification(helper.http_part)",
                        "odrl_action.is_modification_from_payload(generic.payload)"),
                Arguments.of("odrl:delete", "odrl_action.is_deletion(helper.http_part)",
                        "odrl_action.is_deletion_from_payload(generic.payload)"),
                Arguments.of("odrl:use", "odrl_action.is_use(helper.http_part)",
                        "odrl_action.is_use_from_payload(generic.payload)"),
                Arguments.of("dome-op:read", "odrl_action.is_read(helper.http_part)",
                        "odrl_action.is_read_from_payload(generic.payload)"),
                Arguments.of("dome-op:modify", "odrl_action.is_modification(helper.http_part)",
                        "odrl_action.is_modification_from_payload(generic.payload)"),
                Arguments.of("dome-op:write", "odrl_action.is_modification(helper.http_part)",
                        "odrl_action.is_modification_from_payload(generic.payload)"),
                Arguments.of("dome-op:create", "dome_action.is_creation(helper.http_part)",
                        "dome_action.is_creation_from_payload(generic.payload)"),
                Arguments.of("tmf:create", "tmf_action.is_creation(helper.http_part)",
                        "tmf_action.is_creation_from_payload(generic.payload)"),
                Arguments.of("tmf:resource", "tmf_lo.resource_type(helper.http_part)",
                        "tmf_lo.resource_type_from_payload(generic.payload)"),
                Arguments.of("tmf:lifecycleStatus", "tmf_lo.life_cycle_status(helper.entity)",
                        "tmf_lo.life_cycle_status(generic.resource_entity)"),
                Arguments.of("dome-op:relatedParty_role", "dome_lo.related_party_role(helper.entity)",
                        "dome_lo.related_party_roles(generic.resource_entity)"),
                Arguments.of("dome-op:validFor_startDateTime", "dome_lo.valid_for_start_date_time(helper.entity)",
                        "dome_lo.valid_for_start_date_time(generic.resource_entity)"),
                Arguments.of("dome-op:validFor_endDateTime", "dome_lo.valid_for_end_date_time(helper.entity)",
                        "dome_lo.valid_for_end_date_time(generic.resource_entity)"))
                .flatMap(arguments -> {
                    Object[] row = arguments.get();
                    return Stream.of(
                            Arguments.of(row[0], EvaluationContext.HTTP, row[1], row[2]),
                            Arguments.of(row[0], EvaluationContext.JSON, row[2], row[1]));
                });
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

    @ParameterizedTest(name = "{0}, policy {1}, target={2}, assignee={3} -> failed={4}")
    @MethodSource("targetAndAssigneePresence")
    @DisplayName("Target and assignee are mandatory in HTTP and optional in JSON.")
    void requiresTargetAndAssigneeOnlyForHttp(EvaluationContext context, String policyIdKey, boolean hasTarget,
                                              boolean hasAssignee, boolean expectFailure, String expectedTarget) {
        Map<String, Object> permission = new LinkedHashMap<>();
        permission.put("odrl:action", Map.of("@id", "odrl:use"));
        if (hasTarget) {
            permission.put("odrl:target", TARGET_ID);
        }
        if (hasAssignee) {
            permission.put("odrl:assignee", ASSIGNEE_ID);
        }

        MappingResult result = createMapper().mapOdrl(wrapPermission(policyIdKey, permission), context);

        assertEquals(expectFailure, result.isFailed(), "Unexpected failure state: " + result.getFailureReasons());
        if (expectFailure) {
            return;
        }
        String rego = result.getRego(TEST_PACKAGE_NAME);
        assertEquals(hasAssignee, rego.contains(ASSIGNEE_ID), "Assignee rule presence is wrong: " + rego);
        for (String targetId : List.of(TARGET_ID, POLICY_UID)) {
            assertEquals(targetId.equals(expectedTarget), rego.contains(targetId),
                    String.format("Target `%s` presence is wrong: %s", targetId, rego));
        }
    }

    @ParameterizedTest(name = "{0}, extra key {1} -> failed={2}")
    @MethodSource("permissionKeys")
    @DisplayName("JSON rejects permission keys the mapper does not evaluate; HTTP ignores them.")
    void rejectsUnknownPermissionKeysOnlyForJson(EvaluationContext context, String extraKey, boolean expectFailure) {
        Map<String, Object> permission = new LinkedHashMap<>();
        permission.put("odrl:action", Map.of("@id", "odrl:use"));
        permission.put("odrl:target", TARGET_ID);
        permission.put("odrl:assignee", ASSIGNEE_ID);
        permission.put(extraKey, ASSIGNEE_ID);

        MappingResult result = createMapper().mapOdrl(wrapPermission(ID_KEY, permission), context);

        assertEquals(expectFailure, result.isFailed(), "Unexpected failure state: " + result.getFailureReasons());
        if (expectFailure) {
            assertTrue(String.join(" ", result.getFailureReasons()).contains(extraKey),
                    "The failure should name the key: " + result.getFailureReasons());
        }
    }

    static Stream<Arguments> permissionKeys() {
        return Stream.of(
                Arguments.of(EvaluationContext.JSON, "odrl:asignee", true),
                Arguments.of(EvaluationContext.JSON, "odrl:constrant", true),
                Arguments.of(EvaluationContext.JSON, "odrl:assigner", false),
                Arguments.of(EvaluationContext.JSON, "odrl:uid", false),
                Arguments.of(EvaluationContext.HTTP, "odrl:asignee", false),
                Arguments.of(EvaluationContext.HTTP, "odrl:constrant", false));
    }

    static Stream<Arguments> targetAndAssigneePresence() {
        return Stream.of(
                Arguments.of(EvaluationContext.HTTP, ID_KEY, true, true, false, TARGET_ID),
                Arguments.of(EvaluationContext.HTTP, ID_KEY, false, true, true, null),
                Arguments.of(EvaluationContext.HTTP, ID_KEY, true, false, true, null),
                Arguments.of(EvaluationContext.HTTP, ID_KEY, false, false, true, null),
                // legacy: HTTP reads a top-level odrl:uid as the target of permissions without one
                Arguments.of(EvaluationContext.HTTP, UID_KEY, false, true, false, POLICY_UID),
                Arguments.of(EvaluationContext.JSON, ID_KEY, true, true, false, TARGET_ID),
                Arguments.of(EvaluationContext.JSON, ID_KEY, false, true, false, null),
                Arguments.of(EvaluationContext.JSON, ID_KEY, true, false, false, TARGET_ID),
                Arguments.of(EvaluationContext.JSON, ID_KEY, false, false, false, null),
                Arguments.of(EvaluationContext.JSON, UID_KEY, false, false, false, null));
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

        return wrapPermission(UID_KEY, permission);
    }

    private static Map<String, Object> createActionPolicy(String action) {
        Map<String, Object> permission = new LinkedHashMap<>();
        permission.put("odrl:assignee", ASSIGNEE_ID);
        permission.put("odrl:action", Map.of("@id", action));
        permission.put("odrl:target", TARGET_ID);
        return wrapPermission(UID_KEY, permission);
    }

    private static Map<String, Object> wrapPermission(String policyIdKey, Map<String, Object> permission) {
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("@type", "odrl:Policy");
        policy.put(policyIdKey, POLICY_UID);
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
