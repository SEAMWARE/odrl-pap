package org.fiware.odrl.persistence;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class LegacyPolicyCheckTest {

    private static final String LEGACY_REGO = "package abc\n\nimport rego.v1\n\nis_allowed if {\n\ttrue\n}";
    private static final String CURRENT_REGO =
            "package abc\n\nimport rego.v1\n\ndefault is_allowed := false\n\nis_allowed if {\n\ttrue\n}";

    @ParameterizedTest(name = "{0} -> legacy={2}")
    @MethodSource("storedRego")
    void detectsRegoWithoutDefaultDeny(String description, String rego, boolean expectLegacy) {
        PolicyEntity policyEntity = new PolicyEntity();
        if (rego != null) {
            Policy policy = new Policy();
            policy.setPolicy(rego);
            policyEntity.setRego(policy);
        }
        assertEquals(expectLegacy, LegacyPolicyCheck.isLegacy(policyEntity));
    }

    static Stream<Arguments> storedRego() {
        return Stream.of(
                Arguments.of("rego without default deny", LEGACY_REGO, true),
                Arguments.of("rego with default deny", CURRENT_REGO, false),
                Arguments.of("no rego", null, false));
    }
}
