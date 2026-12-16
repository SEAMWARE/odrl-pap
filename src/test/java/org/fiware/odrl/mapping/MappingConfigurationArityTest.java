package org.fiware.odrl.mapping;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.fiware.odrl.jsonld.EvaluationContext;
import org.fiware.odrl.rego.RegoMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Guards that every JSON-mode override in {@code mapping.json} expects as many parameters as its default
 * rego-method, since {@code /mappings} and the editor derive the parameter count from the default only.
 */
public class MappingConfigurationArityTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String MAPPING_RESOURCE = "mapping.json";

    @ParameterizedTest(name = "{0}")
    @MethodSource("jsonOverrides")
    @DisplayName("A JSON-mode rego-method must declare as many parameters as the default rego-method.")
    void jsonRegoMethodKeepsArity(String key, RegoMethod regoMethod) {
        assertEquals(regoMethod.parameterCount(), regoMethod.forContext(EvaluationContext.JSON).parameterCount(),
                String.format("The JSON-mode rego-method of `%s` changes the parameter count.", key));
    }

    /** Every {@code mapping.json} entry that configures a {@code jsonRegoMethod}. */
    static Stream<Arguments> jsonOverrides() {
        MappingConfiguration configuration = loadMappingConfiguration();
        return configuration.entrySet().stream()
                .flatMap(attribute -> attribute.getValue().entrySet().stream()
                        .flatMap(namespace -> namespace.getValue().entrySet().stream()
                                .filter(entry -> entry.getValue().jsonRegoMethod() != null)
                                .map(entry -> Arguments.of(
                                        String.format("%s %s:%s", attribute.getKey(), namespace.getKey(), entry.getKey()),
                                        entry.getValue()))));
    }

    private static MappingConfiguration loadMappingConfiguration() {
        try (InputStream is = MappingConfigurationArityTest.class.getClassLoader().getResourceAsStream(MAPPING_RESOURCE)) {
            return OBJECT_MAPPER.readValue(is, MappingConfiguration.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
