package org.fiware.odrl.rego;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.quarkus.runtime.annotations.RegisterForReflection;
import org.fiware.odrl.jsonld.EvaluationContext;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A single rego-method as configured in the mapping configuration.
 *
 * <p>The {@code regoMethod} is a {@link String#format(String, Object...)} template. Mappings that need
 * additional information from the policy - for example {@code http:bodyValue}, which needs the path of
 * the body-element to read - declare that information as a format parameter (e.g.
 * {@code http_lo.body_value(helper.http_part.body, %s)}). Such a template must never be emitted as-is,
 * since the unresolved parameter would end up in the generated rego and break its compilation.</p>
 *
 * <p>A mapping may narrow the parameters it accepts via {@code parameterPattern}. The json-path based operands
 * use it to reject anything that is not a dot-notation path, since such a value could never match a document and
 * only ever reaches the generated rego as a literal.</p>
 *
 * @param regoPackage      the rego package to import, including its alias
 * @param regoMethod       the rego-method template, potentially containing format parameters
 * @param description      a human-readable description, served via the mappings endpoint
 * @param parameterPattern a regular expression every parameter from the policy has to match, {@code null} if the
 *                         mapping accepts any value
 * @param jsonRegoMethod   the rego-method template used in {@link EvaluationContext#JSON}, {@code null} to use
 *                         {@code regoMethod} there as well; must declare as many parameters as {@code regoMethod}
 * @author <a href="https://github.com/wistefan">Stefan Wiedemann</a>
 */
@RegisterForReflection
public record RegoMethod(String regoPackage, String regoMethod, String description, String parameterPattern,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String jsonRegoMethod) {

    /**
     * Matches a single format specifier, e.g. {@code %s} or {@code %1$d}, as supported by
     * {@link java.util.Formatter}.
     */
    private static final Pattern FORMAT_SPECIFIER_PATTERN =
            Pattern.compile("%(\\d+\\$)?([-#+ 0,(]*)?(\\d+)?(\\.\\d+)?([a-zA-Z])");

    /**
     * Literal percent-escape, which does not denote a parameter and is therefore removed before counting.
     */
    private static final String ESCAPED_PERCENT = "%%";

    public RegoMethod(String regoPackage, String regoMethod) {
        this(regoPackage, regoMethod, "", null);
    }

    public RegoMethod(String regoPackage, String regoMethod, String description) {
        this(regoPackage, regoMethod, description, null);
    }

    public RegoMethod(String regoPackage, String regoMethod, String description, String parameterPattern) {
        this(regoPackage, regoMethod, description, parameterPattern, null);
    }

    /**
     * Returns the mapping to emit in the given context: a copy carrying {@code jsonRegoMethod} as its
     * {@code regoMethod} in {@link EvaluationContext#JSON} if one is configured, {@code this} otherwise.
     */
    public RegoMethod forContext(EvaluationContext evaluationContext) {
        if (evaluationContext != EvaluationContext.JSON || jsonRegoMethod == null) {
            return this;
        }
        return new RegoMethod(regoPackage, jsonRegoMethod, description, parameterPattern, jsonRegoMethod);
    }

    /**
     * Returns the number of parameters the rego-method template expects, e.g. 1 for
     * {@code http_lo.body_value(helper.http_part.body, %s)} and 0 for {@code http_lo.path(helper.http_part)}.
     *
     * @return the number of format parameters declared by the template, 0 if the template is {@code null}
     */
    public int parameterCount() {
        if (regoMethod == null) {
            return 0;
        }
        Matcher matcher = FORMAT_SPECIFIER_PATTERN.matcher(regoMethod.replace(ESCAPED_PERCENT, ""));
        int parameterCount = 0;
        while (matcher.find()) {
            parameterCount++;
        }
        return parameterCount;
    }

    /**
     * Does the rego-method template expect at least one parameter to be provided by the policy?
     *
     * @return true if the template declares format parameters
     */
    @JsonIgnore
    public boolean isParameterized() {
        return parameterCount() > 0;
    }

    /**
     * Does the given parameter from the policy satisfy the pattern this mapping declares?
     *
     * @param parameter the value the policy provides for the format parameter
     * @return true if the mapping does not declare a pattern or the parameter matches it
     */
    public boolean acceptsParameter(String parameter) {
        if (parameterPattern == null || parameterPattern.isBlank()) {
            return true;
        }
        return Pattern.matches(parameterPattern, parameter);
    }
}
