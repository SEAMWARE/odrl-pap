/* generated using openapi-typescript-codegen -- do not edit */
/* istanbul ignore file */
/* tslint:disable */
/* eslint-disable */
/**
 * Input for evaluating policies against arbitrary JSON payloads (non-HTTP). The `payload` contains the data to evaluate, and the optional `subject` carries identity or credential information about the requesting party.
 *
 */
export type GenericJsonInput = {
    /**
     * JSON payload to evaluate the policy against, e.g. the accessed resource and the requested action. Which fields are read depends on the rego methods configured for the policy's vocabulary (see `GET /mappings`).
     *
     */
    payload: Record<string, any>;
    /**
     * The requesting party, e.g. its identity and the claims of its token, read by the configured rego methods. Its content is trusted as given, so it must come from a token the caller has verified.
     *
     */
    subject?: Record<string, any>;
};

