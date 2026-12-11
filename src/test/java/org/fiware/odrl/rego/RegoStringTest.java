package org.fiware.odrl.rego;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests for {@link RegoString}, the rendering of policy-provided values as rego string literals. A value that is
 * concatenated into the generated rego unescaped would let a policy author close the literal and have the rest of
 * the value compiled as rego, so every character that could terminate or break the literal has to be escaped.
 */
class RegoStringTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("values")
    @DisplayName("A value should be rendered as an escaped rego string literal")
    void testQuote(String description, Object value, String expectedLiteral) {
        assertEquals(expectedLiteral, RegoString.quote(value),
                "The value should be rendered as an escaped rego string literal.");
    }

    /**
     * Values as they can reach the mapper from a policy, with the literal they have to be rendered as.
     */
    static Stream<Arguments> values() {
        return Stream.of(
                Arguments.of("a plain json-path", "$.realm_access.roles", "\"$.realm_access.roles\""),
                Arguments.of("an empty value", "", "\"\""),
                Arguments.of("a quote, which would close the literal",
                        "$.a\") or true or eq(\"", "\"$.a\\\") or true or eq(\\\"\""),
                Arguments.of("a backslash, which would escape the closing quote",
                        "$.a\\", "\"$.a\\\\\""),
                Arguments.of("a backslash followed by a quote",
                        "\\\"", "\"\\\\\\\"\""),
                Arguments.of("a newline, which would end the rego expression",
                        "a\nb", "\"a\\nb\""),
                Arguments.of("the remaining short escapes", "\b\f\r\t", "\"\\b\\f\\r\\t\""),
                Arguments.of("a control character without a short form", "a\u0000b", "\"a\\u0000b\""),
                Arguments.of("a non-string value", 42, "\"42\"")
        );
    }
}
