package org.fiware.odrl.mapping;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.inject.Instance;
import org.fiware.odrl.jsonld.EvaluationContext;
import org.fiware.odrl.verification.TypeVerifier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import java.io.InputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that every permission becomes its own {@code is_allowed} alternative and that the policy denies by default.
 */
public class PermissionAlternativesMappingTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TEST_PACKAGE_NAME = "test.policy";

    private static final String DEFAULT_DENY = "default is_allowed := false";
    private static final String RULE_HEAD = "is_allowed if {";

    private static final String READ_ACTION = "json:read";
    private static final String USE_ACTION = "json:use";
    private static final String READ_RULE = "json_action.is_read(";
    private static final String USE_RULE = "json_action.is_use(";
    private static final String DOCUMENT_TYPE = "document";
    private static final String DATASET_TYPE = "dataset";

    private static MappingConfiguration mappingConfiguration;

    @BeforeAll
    static void loadMappingConfiguration() throws Exception {
        try (InputStream is = PermissionAlternativesMappingTest.class.getClassLoader()
                .getResourceAsStream("mapping.json")) {
            assertNotNull(is, "mapping.json should be on the classpath");
            mappingConfiguration = OBJECT_MAPPER.readValue(is, MappingConfiguration.class);
        }
    }

    /**
     * Each expected block lists the fragments it must contain; fragments of every other block must be absent from it.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("permissionPolicies")
    @DisplayName("Every permission should be mapped to its own is_allowed rule, behind a default deny.")
    void testPermissionsAreAlternatives(String description, Map<String, Object> policy,
                                        List<List<String>> expectedBlocks) {
        MappingResult result = createMapper().mapOdrl(policy, EvaluationContext.JSON);
        assertFalse(result.isFailed(), "The mapping should not fail: " + result.getFailureReasons());

        String rego = result.getRego(TEST_PACKAGE_NAME);
        assertTrue(rego.contains(DEFAULT_DENY), "The rego should deny by default: " + rego);
        assertTrue(rego.indexOf(DEFAULT_DENY) < rego.indexOf(RULE_HEAD),
                "The default should precede the rules: " + rego);

        List<String> blocks = Arrays.stream(rego.split(Pattern.quote(RULE_HEAD))).skip(1).toList();
        assertEquals(expectedBlocks.size(), blocks.size(), "Each permission should yield one rule: " + rego);
        for (int i = 0; i < blocks.size(); i++) {
            String block = blocks.get(i);
            for (int j = 0; j < expectedBlocks.size(); j++) {
                boolean expectedHere = i == j;
                expectedBlocks.get(j).forEach(fragment -> assertEquals(expectedHere, block.contains(fragment),
                        String.format("Fragment `%s` presence in block %s is wrong: %s", fragment, block, rego)));
            }
        }
    }

    static Stream<Arguments> permissionPolicies() {
        List<String> readBlock = List.of(READ_RULE, quoted(DOCUMENT_TYPE));
        List<String> useBlock = List.of(USE_RULE, quoted(DATASET_TYPE));
        return Stream.of(
                Arguments.of("a single permission",
                        policy("urn:test:single", permission(READ_ACTION, DOCUMENT_TYPE)),
                        List.of(readBlock)),
                Arguments.of("two permissions",
                        policy("urn:test:two", List.of(permission(READ_ACTION, DOCUMENT_TYPE),
                                permission(USE_ACTION, DATASET_TYPE))),
                        List.of(readBlock, useBlock)),
                Arguments.of("two graph policies with one permission each",
                        Map.of("@graph", List.of(
                                policy("urn:test:graph-read", permission(READ_ACTION, DOCUMENT_TYPE)),
                                policy("urn:test:graph-use", permission(USE_ACTION, DATASET_TYPE)))),
                        List.of(readBlock, useBlock))
        );
    }

    private static String quoted(String value) {
        return String.format("\"%s\"", value);
    }

    private static Map<String, Object> policy(String uid, Object permission) {
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("@type", "odrl:Policy");
        policy.put("odrl:uid", uid);
        policy.put("odrl:permission", permission);
        return policy;
    }

    private static Map<String, Object> permission(String action, String payloadType) {
        Map<String, Object> constraint = new LinkedHashMap<>();
        constraint.put("odrl:leftOperand", "json:payloadType");
        constraint.put("odrl:operator", "odrl:eq");
        constraint.put("odrl:rightOperand", payloadType);

        Map<String, Object> permission = new LinkedHashMap<>();
        permission.put("odrl:target", "urn:test:resource");
        permission.put("odrl:assignee", "json:any");
        permission.put("odrl:action", Map.of("@id", action));
        permission.put("odrl:constraint", constraint);
        return permission;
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
