package org.fiware.odrl.jsonld;

/**
 * Represents the evaluation context for a policy. {@code POST /validate} selects
 * {@link #JSON} when the request carries a {@code jsonInput}, {@link #HTTP} otherwise.
 * The context controls how the validation input is structured and which rego
 * methods the mapper emits.
 *
 * <ul>
 *   <li>{@link #HTTP} — the default; wraps a {@code TestRequest} as
 *       {@code {"input": {"request": testRequest}}} for API gateway (APISIX/Kong)
 *       evaluation.</li>
 *   <li>{@link #JSON} — wraps a {@code GenericJsonInput} as
 *       {@code {"input": {"request": {"payload": ..., "subject": ...}}}} for
 *       arbitrary JSON payload evaluation.</li>
 * </ul>
 *
 * <p>This enum is <em>not</em> related to the {@link org.fiware.odrl.Pep} enum,
 * which selects the API gateway type.</p>
 */
public enum EvaluationContext {

    /**
     * HTTP request evaluation context (default), used for gateway evaluation
     * and whenever no {@code jsonInput} is given.
     */
    HTTP,

    /**
     * Generic JSON payload evaluation context, used when a {@code jsonInput}
     * is given.
     */
    JSON
}
