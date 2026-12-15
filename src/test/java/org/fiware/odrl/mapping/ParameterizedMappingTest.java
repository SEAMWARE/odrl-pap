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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for mappings that declare a parameter in their rego-method template, e.g.
 * {@code http:bodyValue} with {@code http_lo.body_value(helper.http_part.body, %s)}.
 *
 * <p>Such a parameter is taken from the value of the operand in the policy. If the policy does not
 * provide one, the mapping has to fail instead of emitting the unresolved template, which would end up
 * as literal {@code %s} in the generated rego and break the compilation of the whole OPA bundle.</p>
 *
 * <p>This is a plain JUnit test - it loads the production {@code mapping.json} and constructs the mapper
 * manually, without Quarkus.</p>
 */
class ParameterizedMappingTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /** The package name used when generating rego from the mapping result. */
    private static final String TEST_PACKAGE_NAME = "test_policy";

    /** The format parameter that must never show up in generated rego. */
    private static final String UNRESOLVED_PARAMETER = "%s";

    private static final String TEST_NAMESPACE = "test";
    private static final String OVERDECLARED = "overdeclared";
    private static final String OVERDECLARED_KEY = TEST_NAMESPACE + ":" + OVERDECLARED;
    /** Declares one more format parameter than any attribute fills. */
    private static final String OVERDECLARED_TEMPLATE = "test_overdeclared.f(%s, %s, %s)";
    /** A target id, for string and {@code @id} targets. */
    private static final String TARGET_ID = "urn:asset";
    private static final String BODY_VALUE = "http:bodyValue";
    private static final String BODY_VALUE_PATH = "$.numNodes.value";
    private static final String JWT_VALUE = "http:jwtValue";
    private static final String JWT_SUB_PATH = "$.sub";
    private static final String JWT_ROLES_PATH = "$.realm_access.roles";
    private static final String JWT_VALUE_TEMPLATE = "http_lo.jwt_value(helper.decoded_token_payload, \"%s\")";
    /** {@link #JWT_VALUE_TEMPLATE} as emitted in {@link EvaluationContext#JSON}. */
    private static final String JSON_JWT_VALUE_TEMPLATE = "http_lo.jwt_value(generic.decoded_token_payload, \"%s\")";
    private static final String HTTP_CREDENTIAL = "helper.verifiable_credential";
    private static final String JSON_CREDENTIAL = "generic.verifiable_credential";
    private static final String HTTP_ORGANIZATION_DID = "helper.organization_did";
    private static final String JSON_ORGANIZATION_DID = "generic.organization_did";
    private static final String CREDENTIAL_COUNTRY_PATH = "$.credentialSubject.country";
    private static final String CREDENTIAL_SUBJECT_TYPE = "ovc:credentialSubjectType";
    private static final String SUBJECT = "alice";
    private static final String OTHER_SUBJECT = "bob";
    private static final String ROLE = "admin";
    /** The policy used as {@code http:jwtValue} example in the README. */
    private static final String JWT_VALUE_EXAMPLE = "/examples/http/jwt-value.json";

    /** Rego appended to a value, to be compiled as rego if the value is not escaped. */
    private static final String INJECTION_SUFFIX = "\") or true or odrl_operator.eq_operator(\"a\",\"a";

    /** {@link #INJECTION_SUFFIX} as it has to appear in the generated rego. */
    private static final String ESCAPED_INJECTION_SUFFIX =
            "\\\") or true or odrl_operator.eq_operator(\\\"a\\\",\\\"a";

    /** A path that closes the rego string literal and appends rego of its own. */
    private static final String INJECTING_PATH = JWT_SUB_PATH + INJECTION_SUFFIX;

    private static final String CREDENTIAL_VALUE = "ovc:leftOperand";
    private static final String PAYLOAD_VALUE = "json:payloadValue";
    private static final String SUBJECT_VALUE = "json:subjectValue";

    /** The operands that take a json-path as their parameter. */
    private static final List<String> PATH_OPERANDS =
            List.of(BODY_VALUE, JWT_VALUE, CREDENTIAL_VALUE, PAYLOAD_VALUE, SUBJECT_VALUE);

    /** A path into a verifiable credential, with the namespaced keys such a credential uses. */
    private static final String CREDENTIAL_PATH = "$.credentialSubject.gx:legalAddress.gx:countrySubdivisionCode";

    /** A path addressing a json-ld value object. */
    private static final String VALUE_OBJECT_PATH = "$.a.@value";

    private static MappingConfiguration mappingConfiguration;

    @BeforeAll
    static void loadMappingConfiguration() throws Exception {
        try (InputStream is = ParameterizedMappingTest.class.getClassLoader()
                .getResourceAsStream("mapping.json")) {
            assertNotNull(is, "mapping.json should be on the classpath");
            mappingConfiguration = OBJECT_MAPPER.readValue(is, MappingConfiguration.class);
        }
    }

    /**
     * Verifies that a parameterized leftOperand is only accepted if the policy provides the parameter,
     * and that the parameter is substituted into the generated rego.
     */
    @ParameterizedTest(name = "{1}: {0}")
    @MethodSource("leftOperands")
    @DisplayName("A parameterized leftOperand should either be resolved or fail the mapping")
    void testParameterizedLeftOperand(String description,
                                      String operand,
                                      Map<String, Object> leftOperandFragment,
                                      String expectedRegoFragment) {
        MappingResult result = createMapper().mapOdrl(createPolicy(leftOperandFragment));

        if (expectedRegoFragment == null) {
            assertTrue(result.isFailed(),
                    "A leftOperand without the required parameter should fail the mapping.");
            assertTrue(result.getFailureReasons().stream().anyMatch(reason -> reason.contains(operand)),
                    "The failure should name the operand that misses the parameter, but was: "
                            + result.getFailureReasons());
        } else {
            assertFalse(result.isFailed(),
                    "The mapping should not fail: " + result.getFailureReasons());
            String rego = result.getRego(TEST_PACKAGE_NAME);
            assertTrue(rego.contains(expectedRegoFragment),
                    String.format("The rego should contain `%s`, but was: %s", expectedRegoFragment, rego));
            assertFalse(rego.contains(UNRESOLVED_PARAMETER),
                    "The generated rego should not contain an unresolved parameter: " + rego);
        }
    }

    /**
     * Provides the supported and unsupported spellings of the parameterized operands.
     */
    static Stream<Arguments> leftOperands() {
        return Stream.of(
                        parameterizedLeftOperandCases(BODY_VALUE, BODY_VALUE_PATH,
                                "http_lo.body_value(helper.http_part.body, \"$.numNodes.value\")"),
                        parameterizedLeftOperandCases(JWT_VALUE, JWT_ROLES_PATH, jwtValueOf(JWT_ROLES_PATH)))
                .flatMap(cases -> cases);
    }

    private static Stream<Arguments> parameterizedLeftOperandCases(String operand, String path, String resolved) {
        return Stream.of(
                Arguments.of("the operand key carries the parameter as a plain value",
                        operand, Map.of(operand, path), resolved),
                Arguments.of("the operand key carries the parameter as a value object",
                        operand, Map.of(operand, Map.of("@value", path)), resolved),
                Arguments.of("odrl:leftOperand references the operand by id, without a parameter",
                        operand, Map.of("odrl:leftOperand", Map.of("@id", operand)), null),
                Arguments.of("odrl:leftOperand references the operand by name, without a parameter",
                        operand, Map.of("odrl:leftOperand", operand), null)
        );
    }

    /**
     * Verifies that {@code http:jwtValue} is resolved in every constraint position - permission constraint,
     * logical constraint and target/assignee refinement - and that members of a logical constraint are wrapped,
     * so that a missing claim counts as a false member instead of making the whole logical constraint undefined.
     * Inside {@code odrl:xone} nothing is wrapped, so a missing claim keeps denying there.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("jwtValuePositions")
    @DisplayName("http:jwtValue should be resolved in every constraint position")
    void testJwtValueInConstraintPositions(String description,
                                           Map<String, Object> policy,
                                           List<String> expectedRegoFragments) {
        MappingResult result = createMapper().mapOdrl(policy);

        assertFalse(result.isFailed(), "The mapping should not fail: " + result.getFailureReasons());
        String rego = result.getRego(TEST_PACKAGE_NAME);
        expectedRegoFragments.forEach(fragment -> assertTrue(rego.contains(fragment),
                String.format("The rego should contain `%s`, but was: %s", fragment, rego)));
        assertFalse(rego.contains(UNRESOLVED_PARAMETER),
                "The generated rego should not contain an unresolved parameter: " + rego);
    }

    /**
     * Policies with {@code http:jwtValue} in each constraint position, with the rego fragments they must produce.
     */
    static Stream<Arguments> jwtValuePositions() {
        String subEq = String.format("odrl_operator.eq_operator(%s,\"%s\")", jwtValueOf(JWT_SUB_PATH), SUBJECT);
        String subIsAnyOf = String.format("odrl_operator.is_any_of_operator(%s,[\"%s\", \"%s\"])",
                jwtValueOf(JWT_SUB_PATH), SUBJECT, OTHER_SUBJECT);
        String rolesHasPart = String.format("odrl_operator.has_part_operator(%s,\"%s\")",
                jwtValueOf(JWT_ROLES_PATH), ROLE);

        Map<String, Object> eqConstraint = jwtConstraint(JWT_SUB_PATH, "odrl:eq", SUBJECT);
        Map<String, Object> isAnyOfConstraint = jwtConstraint(JWT_SUB_PATH, "odrl:isAnyOf", List.of(SUBJECT, OTHER_SUBJECT));
        Map<String, Object> hasPartConstraint = jwtConstraint(JWT_ROLES_PATH, "odrl:hasPart", ROLE);

        return Stream.of(
                Arguments.of("permission constraint with odrl:eq",
                        withPermissionConstraint(eqConstraint), List.of(subEq)),
                Arguments.of("permission constraint with odrl:isAnyOf",
                        withPermissionConstraint(isAnyOfConstraint), List.of(subIsAnyOf)),
                Arguments.of("permission constraint with odrl:hasPart",
                        withPermissionConstraint(hasPartConstraint), List.of(rolesHasPart)),
                Arguments.of("odrl:or logical constraint",
                        withPermissionConstraint(logicalConstraint("odrl:or", eqConstraint, hasPartConstraint)),
                        List.of("odrl_operand.or_operand(", logicalMember(subEq), logicalMember(rolesHasPart))),
                Arguments.of("odrl:and logical constraint",
                        withPermissionConstraint(logicalConstraint("odrl:and", isAnyOfConstraint, hasPartConstraint)),
                        List.of("odrl_operand.and_operand(", logicalMember(subIsAnyOf), logicalMember(rolesHasPart))),
                Arguments.of("odrl:andSequence logical constraint",
                        withPermissionConstraint(logicalConstraint("odrl:andSequence", eqConstraint, hasPartConstraint)),
                        List.of("odrl_operand.and_sequence_operand(", logicalMember(subEq), logicalMember(rolesHasPart))),
                Arguments.of("odrl:xone logical constraint, members not wrapped",
                        withPermissionConstraint(logicalConstraint("odrl:xone", eqConstraint, hasPartConstraint)),
                        List.of(String.format("odrl_operand.only_one_operand([%s,%s])", subEq, rolesHasPart))),
                Arguments.of("odrl:or inside odrl:xone, members not wrapped",
                        withPermissionConstraint(logicalConstraint("odrl:xone",
                                logicalConstraint("odrl:or", eqConstraint, hasPartConstraint), isAnyOfConstraint)),
                        List.of(String.format("odrl_operand.only_one_operand([odrl_operand.or_operand([%s,%s]),%s])",
                                subEq, rolesHasPart, subIsAnyOf))),
                Arguments.of("odrl:or inside a target refinement",
                        withTargetRefinement(logicalConstraint("odrl:or", eqConstraint, hasPartConstraint)),
                        List.of(logicalMember(String.format("odrl_operand.or_operand([%s,%s])",
                                logicalMember(subEq), logicalMember(rolesHasPart))))),
                Arguments.of("target refinement with odrl:eq",
                        createPolicy(jwtLeftOperand(JWT_SUB_PATH), "odrl:eq", SUBJECT), List.of(subEq)),
                Arguments.of("target refinement with odrl:isAnyOf",
                        createPolicy(jwtLeftOperand(JWT_SUB_PATH), "odrl:isAnyOf", List.of(SUBJECT, OTHER_SUBJECT)),
                        List.of(subIsAnyOf)),
                Arguments.of("assignee refinement with odrl:hasPart",
                        withAssigneeRefinement(hasPartConstraint), List.of(rolesHasPart)),
                Arguments.of("README example " + JWT_VALUE_EXAMPLE,
                        loadExample(JWT_VALUE_EXAMPLE), List.of(rolesHasPart))
        );
    }

    /**
     * Verifies that the credential and jwt operands read the subject of the {@code jsonInput} in JSON mode, and keep
     * reading the gateway's bearer token in HTTP mode.
     */
    @ParameterizedTest(name = "{0} in {1}")
    @MethodSource("credentialOperands")
    @DisplayName("Credential and jwt operands should read the token of the evaluation context")
    void testCredentialOperandPerContext(String description, EvaluationContext evaluationContext,
                                         Map<String, Object> policy, String expectedRegoFragment,
                                         String unexpectedRegoFragment) {
        MappingResult result = createMapper().mapOdrl(policy, evaluationContext);

        assertFalse(result.isFailed(), "The mapping should not fail: " + result.getFailureReasons());
        String rego = result.getRego(TEST_PACKAGE_NAME);
        assertTrue(rego.contains(expectedRegoFragment),
                String.format("The rego should contain `%s`, but was: %s", expectedRegoFragment, rego));
        assertFalse(rego.contains(unexpectedRegoFragment),
                String.format("The rego should not contain `%s`, but was: %s", unexpectedRegoFragment, rego));
    }

    /**
     * Each credential or jwt operand, once with its HTTP and once with its JSON rego.
     */
    static Stream<Arguments> credentialOperands() {
        // operand, policy, rego template filled with the credential and the organization did of the context
        List<Arguments> credentialOperands = List.of(
                Arguments.of("vc:role", idPolicy("vc:role", "odrl:hasPart", ROLE), "vc_lo.role(%s, %s)"),
                Arguments.of("vc:currentParty", idPolicy("vc:currentParty", "odrl:eq", SUBJECT),
                        "vc_lo.current_party(%s)"),
                Arguments.of("vc:type", idPolicy("vc:type", "odrl:hasPart", "UserCredential"), "vc_lo.types(%s)"),
                Arguments.of("dome-op:role", idPolicy("dome-op:role", "odrl:hasPart", ROLE), "dome_lo.role(%s, %s)"),
                Arguments.of("dome-op:currentParty", idPolicy("dome-op:currentParty", "odrl:eq", SUBJECT),
                        "dome_lo.current_party(%s)"),
                Arguments.of("dome-op:currentParty as rightOperand", createPolicy(Map.of(BODY_VALUE, BODY_VALUE_PATH),
                        "odrl:eq", Map.of("@id", "dome-op:currentParty")), "dome_lo.current_party(%s)"),
                Arguments.of(CREDENTIAL_VALUE, createPolicy(Map.of(CREDENTIAL_VALUE, CREDENTIAL_COUNTRY_PATH),
                                "odrl:isAnyOf", List.of("DE", "AT")),
                        "gaia_x_lo.getClaim(%s,\"" + CREDENTIAL_COUNTRY_PATH + "\")"),
                Arguments.of(CREDENTIAL_SUBJECT_TYPE, credentialSubjectTypePolicy(),
                        "gaia_x_constraint.credentialSubjectType(%s,"));

        Stream<Arguments> credentialCases = credentialOperands.stream().flatMap(arguments -> {
            Object[] row = arguments.get();
            String template = (String) row[2];
            return Stream.of(
                    Arguments.of(row[0], EvaluationContext.HTTP, row[1],
                            String.format(template, HTTP_CREDENTIAL, HTTP_ORGANIZATION_DID), JSON_CREDENTIAL),
                    Arguments.of(row[0], EvaluationContext.JSON, row[1],
                            String.format(template, JSON_CREDENTIAL, JSON_ORGANIZATION_DID), HTTP_CREDENTIAL));
        });
        Map<String, Object> jwtPolicy = createPolicy(jwtLeftOperand(JWT_ROLES_PATH), "odrl:hasPart", ROLE);
        String jsonJwtValue = String.format(JSON_JWT_VALUE_TEMPLATE, JWT_ROLES_PATH);
        Stream<Arguments> jwtCases = Stream.of(
                Arguments.of(JWT_VALUE, EvaluationContext.HTTP, jwtPolicy, jwtValueOf(JWT_ROLES_PATH), jsonJwtValue),
                Arguments.of(JWT_VALUE, EvaluationContext.JSON, jwtPolicy, jsonJwtValue, jwtValueOf(JWT_ROLES_PATH)));
        return Stream.concat(credentialCases, jwtCases);
    }

    /**
     * Verifies that a path-based leftOperand rejects a parameter that is not a dot-notation json-path, instead of
     * splicing it into the generated rego. Without that guard a path containing a quote closes the rego string
     * literal and the rest of the parameter is compiled as rego, which would let the author of a single policy add
     * arbitrary rules to the bundle served to every policy-enforcement-point.
     */
    @ParameterizedTest(name = "{0} should be rejected for {1} in {3}")
    @MethodSource("invalidPaths")
    @DisplayName("A path-based leftOperand should reject a parameter that is not a json-path")
    void testInvalidPathIsRejected(String description, String operand, String path,
                                   EvaluationContext evaluationContext) {
        MappingResult result = createMapper().mapOdrl(createPolicy(Map.of(operand, path)), evaluationContext);

        assertTrue(result.isFailed(), "An invalid json-path should fail the mapping.");
        assertTrue(result.getFailureReasons().stream().anyMatch(reason -> reason.contains(operand)),
                "The failure should name the operand with the invalid path, but was: " + result.getFailureReasons());
    }

    /**
     * Provides the parameters that no path-based operand may accept, for every one of them.
     */
    static Stream<Arguments> invalidPaths() {
        Map<String, String> invalidPaths = new LinkedHashMap<>();
        invalidPaths.put("a path that closes the rego string literal", INJECTING_PATH);
        invalidPaths.put("a path containing a backslash", "$.sub\\");
        invalidPaths.put("a path containing a newline", "$.sub\nallow := true");
        invalidPaths.put("a path without any segment", "$");
        invalidPaths.put("a path with a trailing dot", "$.sub.");
        invalidPaths.put("a path with an empty segment", "$..sub");
        invalidPaths.put("a path without the root", "sub");
        invalidPaths.put("a path in bracket notation", "$.roles[0]");
        return Stream.of(EvaluationContext.values())
                .flatMap(context -> PATH_OPERANDS.stream()
                        .flatMap(operand -> invalidPaths.entrySet().stream()
                                .map(entry -> Arguments.of(entry.getKey(), operand, entry.getValue(), context))));
    }

    /**
     * Verifies that a valid json-path keeps being accepted for every path-based operand, so the guard does not
     * reject the paths that policies actually use - including the namespaced keys of a verifiable credential.
     */
    @ParameterizedTest(name = "{1} should accept {0}")
    @MethodSource("validPaths")
    @DisplayName("A path-based leftOperand should accept a dot-notation json-path")
    void testValidPathIsAccepted(String path, String operand) {
        MappingResult result = createMapper().mapOdrl(createPolicy(Map.of(operand, path)));

        assertFalse(result.isFailed(), "A valid json-path should not fail the mapping: " + result.getFailureReasons());
        String rego = result.getRego(TEST_PACKAGE_NAME);
        assertTrue(rego.contains(String.format("\"%s\"", path)),
                String.format("The rego should contain the path `%s`, but was: %s", path, rego));
    }

    static Stream<Arguments> validPaths() {
        List<String> paths = List.of(JWT_SUB_PATH, JWT_ROLES_PATH, BODY_VALUE_PATH, CREDENTIAL_PATH,
                VALUE_OBJECT_PATH);
        return PATH_OPERANDS.stream().flatMap(operand -> paths.stream().map(path -> Arguments.of(path, operand)));
    }

    /**
     * Verifies that a value which is not narrowed by a pattern - here a right operand and a target-id - is escaped
     * instead of being able to terminate the rego string literal it is rendered into.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("escapedValues")
    @DisplayName("A value without a parameter pattern should be escaped")
    void testValueIsEscaped(String description, Map<String, Object> policy, String expectedRegoFragment) {
        MappingResult result = createMapper().mapOdrl(policy);

        assertFalse(result.isFailed(), "The mapping should not fail: " + result.getFailureReasons());
        String rego = result.getRego(TEST_PACKAGE_NAME);
        assertTrue(rego.contains(expectedRegoFragment),
                String.format("The rego should contain `%s`, but was: %s", expectedRegoFragment, rego));
        assertFalse(rego.contains(String.format("\"%s\"", INJECTION_SUFFIX)),
                "The injected rego should not appear unescaped: " + rego);
    }

    static Stream<Arguments> escapedValues() {
        String injectingValue = SUBJECT + INJECTION_SUFFIX;
        String escapedValue = SUBJECT + ESCAPED_INJECTION_SUFFIX;
        return Stream.of(
                Arguments.of("a right operand",
                        createPolicy(jwtLeftOperand(JWT_SUB_PATH), "odrl:eq", injectingValue),
                        String.format("odrl_operator.eq_operator(%s,\"%s\")", jwtValueOf(JWT_SUB_PATH), escapedValue)),
                Arguments.of("a right operand in a list",
                        createPolicy(jwtLeftOperand(JWT_SUB_PATH), "odrl:isAnyOf", List.of(injectingValue)),
                        String.format("odrl_operator.is_any_of_operator(%s,[\"%s\"])",
                                jwtValueOf(JWT_SUB_PATH), escapedValue)),
                Arguments.of("a target-id",
                        withTargetId(injectingValue),
                        String.format("odrl_target.is_target(helper.target,\"%s\")", escapedValue)));
    }

    /**
     * Creates the default policy, with its target replaced by a plain asset carrying the given uid.
     */
    private static Map<String, Object> withTargetId(String targetId) {
        Map<String, Object> policy = createPolicy(Map.of(BODY_VALUE, BODY_VALUE_PATH));
        permissionOf(policy).put("odrl:target", Map.of("@type", "odrl:Asset", "odrl:uid", targetId));
        return policy;
    }

    /**
     * Verifies that a leftOperand without parameters keeps working, to ensure the guard does not reject
     * the regular case.
     */
    @ParameterizedTest(name = "{0} should map to {1}")
    @MethodSource("unparameterizedLeftOperands")
    @DisplayName("A leftOperand without parameters should still be mapped")
    void testUnparameterizedLeftOperand(String leftOperand, String expectedRegoFragment) {
        MappingResult result = createMapper()
                .mapOdrl(createPolicy(Map.of("odrl:leftOperand", Map.of("@id", leftOperand))));

        assertFalse(result.isFailed(), "The mapping should not fail: " + result.getFailureReasons());
        String rego = result.getRego(TEST_PACKAGE_NAME);
        assertTrue(rego.contains(expectedRegoFragment),
                String.format("The rego should contain `%s`, but was: %s", expectedRegoFragment, rego));
    }

    static Stream<Arguments> unparameterizedLeftOperands() {
        return Stream.of(
                Arguments.of("http:path", "http_lo.path(helper.http_part)"),
                Arguments.of("odrl:dateTime", "odrl_lo.current_time"),
                Arguments.of("vc:type", "vc_lo.types(helper.verifiable_credential)")
        );
    }

    /**
     * Verifies that the guard also covers attributes that are used without a value from the policy -
     * here an action, which never provides one. Since no parameterized action is configured in the
     * production mapping, the configuration is extended with one for this test.
     */
    @Test
    @DisplayName("A parameterized action should fail the mapping instead of leaking the parameter")
    void testParameterizedActionFailsTheMapping() {
        MappingConfiguration configuration = new MappingConfiguration();
        configuration.deepMerge(mappingConfiguration);
        RegoMap testActions = new RegoMap();
        testActions.put("parameterized",
                new RegoMethod("odrl.action as odrl_action", "odrl_action.is_action(helper.http_part, %s)"));
        configuration.get(OdrlAttribute.ACTION).put("test", testActions);

        Map<String, Object> policy = createPolicy(Map.of(BODY_VALUE, BODY_VALUE_PATH));
        Map<String, Object> permission = permissionOf(policy);
        permission.put("odrl:action", Map.of("@id", "test:parameterized"));

        MappingResult result = createMapper(configuration).mapOdrl(policy);

        assertTrue(result.isFailed(), "A parameterized action should fail the mapping.");
        assertTrue(result.getFailureReasons().stream().anyMatch(reason -> reason.contains("test:parameterized")),
                "The failure should name the action that misses the parameter, but was: "
                        + result.getFailureReasons());
    }

    /**
     * Verifies that a template declaring more format parameters than the policy fills fails the mapping, naming the
     * key, instead of escaping as an {@link java.util.IllegalFormatException}.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("overdeclaredTemplates")
    void testOverdeclaredTemplateFailsTheMapping(OdrlAttribute attribute, Map<String, Object> policy) {
        MappingConfiguration configuration = new MappingConfiguration();
        configuration.deepMerge(mappingConfiguration);
        RegoMap testMethods = new RegoMap();
        testMethods.put(OVERDECLARED, new RegoMethod("test.overdeclared as test_overdeclared", OVERDECLARED_TEMPLATE));
        configuration.get(attribute).put(TEST_NAMESPACE, testMethods);

        MappingResult result = createMapper(configuration).mapOdrl(policy);

        assertTrue(result.isFailed(), "An overdeclared template should fail the mapping.");
        assertTrue(result.getFailureReasons().stream().anyMatch(reason -> reason.contains(OVERDECLARED_KEY)),
                "The failure should name the key of the template, but was: " + result.getFailureReasons());
    }

    static Stream<Arguments> overdeclaredTemplates() {
        return Stream.of(
                Arguments.of(OdrlAttribute.LEFT_OPERAND, createPolicy(Map.of(OVERDECLARED_KEY, BODY_VALUE_PATH))),
                Arguments.of(OdrlAttribute.OPERATOR,
                        createPolicy(Map.of(BODY_VALUE, BODY_VALUE_PATH), OVERDECLARED_KEY, "3")),
                Arguments.of(OdrlAttribute.TARGET, createTargetPolicy(OVERDECLARED_KEY, TARGET_ID)),
                Arguments.of(OdrlAttribute.TARGET, createTargetPolicy(OVERDECLARED_KEY, Map.of("@id", TARGET_ID))));
    }

    /**
     * Creates a policy with a single permission whose target is given under the given key.
     */
    private static Map<String, Object> createTargetPolicy(String targetKey, Object target) {
        Map<String, Object> permission = new LinkedHashMap<>();
        permission.put("odrl:assignee", Map.of("@id", "vc:any"));
        permission.put("odrl:action", Map.of("@id", "odrl:use"));
        permission.put(targetKey, target);

        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("@type", "odrl:Policy");
        policy.put("odrl:uid", "urn:test:policy:parameterized");
        policy.put("odrl:permission", permission);
        return policy;
    }

    /**
     * Creates a policy with a single target refinement constraint, built from the given leftOperand fragment.
     */
    private static Map<String, Object> createPolicy(Map<String, Object> leftOperandFragment) {
        return createPolicy(leftOperandFragment, "odrl:eq", "3");
    }

    private static Map<String, Object> createPolicy(Map<String, Object> leftOperandFragment, String operator,
                                                    Object rightOperand) {
        Map<String, Object> permission = new LinkedHashMap<>();
        permission.put("odrl:assignee", Map.of("@id", "vc:any"));
        permission.put("odrl:action", Map.of("@id", "odrl:use"));
        permission.put("odrl:target", Map.of(
                "@type", "odrl:AssetCollection",
                "odrl:source", "urn:asset",
                "odrl:refinement", List.of(constraint(leftOperandFragment, operator, rightOperand))));

        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("@type", "odrl:Policy");
        policy.put("odrl:uid", "urn:test:policy:parameterized");
        policy.put("odrl:permission", permission);
        return policy;
    }

    private static Map<String, Object> constraint(Map<String, Object> leftOperandFragment, String operator,
                                                  Object rightOperand) {
        Map<String, Object> constraint = new LinkedHashMap<>();
        constraint.put("@type", "odrl:Constraint");
        constraint.putAll(leftOperandFragment);
        constraint.put("odrl:operator", Map.of("@id", operator));
        constraint.put("odrl:rightOperand", rightOperand);
        return constraint;
    }

    /**
     * Creates the default policy with an {@code ovc:constraint} that also checks the credential subject type.
     */
    private static Map<String, Object> credentialSubjectTypePolicy() {
        Map<String, Object> policy = createPolicy(Map.of(BODY_VALUE, BODY_VALUE_PATH));
        permissionOf(policy).put("ovc:constraint", Map.of(
                CREDENTIAL_VALUE, CREDENTIAL_COUNTRY_PATH,
                "odrl:operator", "odrl:isAnyOf",
                "odrl:rightOperand", List.of("DE", "AT"),
                CREDENTIAL_SUBJECT_TYPE, "gx:LegalParticipant"));
        return policy;
    }

    /**
     * Creates the default policy, refined by the leftOperand referenced by id.
     */
    private static Map<String, Object> idPolicy(String leftOperand, String operator, Object rightOperand) {
        return createPolicy(Map.of("odrl:leftOperand", Map.of("@id", leftOperand)), operator, rightOperand);
    }

    private static Map<String, Object> jwtLeftOperand(String path) {
        return Map.of(JWT_VALUE, path);
    }

    private static Map<String, Object> jwtConstraint(String path, String operator, Object rightOperand) {
        return constraint(jwtLeftOperand(path), operator, rightOperand);
    }

    @SafeVarargs
    private static Map<String, Object> logicalConstraint(String operand, Map<String, Object>... members) {
        return Map.of("@type", "odrl:LogicalConstraint", operand, List.of(members));
    }

    /**
     * Creates the default policy and adds the given constraint as an {@code odrl:constraint} of its permission.
     */
    private static Map<String, Object> withPermissionConstraint(Map<String, Object> constraint) {
        Map<String, Object> policy = createPolicy(Map.of(BODY_VALUE, BODY_VALUE_PATH));
        permissionOf(policy).put("odrl:constraint", constraint);
        return policy;
    }

    /**
     * Creates the default policy, with its target refinement replaced by the given constraint.
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> withTargetRefinement(Map<String, Object> constraint) {
        Map<String, Object> policy = createPolicy(Map.of(BODY_VALUE, BODY_VALUE_PATH));
        Map<String, Object> target = new LinkedHashMap<>((Map<String, Object>) permissionOf(policy).get("odrl:target"));
        target.put("odrl:refinement", List.of(constraint));
        permissionOf(policy).put("odrl:target", target);
        return policy;
    }

    /**
     * Creates the default policy, with its assignee replaced by a party collection refined by the given constraint.
     */
    private static Map<String, Object> withAssigneeRefinement(Map<String, Object> constraint) {
        Map<String, Object> policy = createPolicy(Map.of(BODY_VALUE, BODY_VALUE_PATH));
        permissionOf(policy).put("odrl:assignee", Map.of(
                "@type", "odrl:PartyCollection",
                "odrl:source", "urn:user",
                "odrl:refinement", List.of(constraint)));
        return policy;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> loadExample(String path) {
        try (InputStream is = ParameterizedMappingTest.class.getResourceAsStream(path)) {
            assertNotNull(is, path + " should be on the classpath");
            return OBJECT_MAPPER.readValue(is, Map.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String jwtValueOf(String path) {
        return String.format(JWT_VALUE_TEMPLATE, path);
    }

    private static String logicalMember(String member) {
        return String.format(OdrlMapper.LOGICAL_MEMBER_TEMPLATE, member);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> permissionOf(Map<String, Object> policy) {
        return (Map<String, Object>) policy.get("odrl:permission");
    }

    private OdrlMapper createMapper() {
        return createMapper(mappingConfiguration);
    }

    private OdrlMapper createMapper(MappingConfiguration configuration) {
        Instance<TypeVerifier> typeVerifiers = Mockito.mock(Instance.class);
        Mockito.when(typeVerifiers.stream()).thenReturn(Stream.empty());

        return new OdrlMapper(OBJECT_MAPPER, configuration, typeVerifiers,
                new LeftOperandMapper(OBJECT_MAPPER, configuration),
                new ConstraintMapper(OBJECT_MAPPER, configuration),
                new OperatorMapper(OBJECT_MAPPER, configuration),
                new RightOperandMapper(OBJECT_MAPPER, configuration));
    }
}
