package org.fiware.odrl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.apicatalog.jsonld.JsonLdError;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.fiware.odrl.jsonld.EvaluationContext;
import org.fiware.odrl.jsonld.JsonLdHandler;
import org.fiware.odrl.mapping.*;
import org.fiware.odrl.persistence.PolicyRepository;
import org.fiware.odrl.rego.DataResponse;
import org.fiware.odrl.rego.OpaDataApi;
import org.openapi.quarkus.odrl_yaml.api.UiApi;
import org.openapi.quarkus.odrl_yaml.model.GenericJsonInput;
import org.openapi.quarkus.odrl_yaml.model.Mapping;
import org.openapi.quarkus.odrl_yaml.model.Mappings;
import org.openapi.quarkus.odrl_yaml.model.ValidationRequest;
import org.openapi.quarkus.odrl_yaml.model.ValidationResponse;
import org.openapi.quarkus.opa_yaml.api.PolicyApiApi;

import java.io.ByteArrayInputStream;
import java.util.*;

/**
 * Implementation of the validation API to support testing of policies.
 *
 * <p>Supports two evaluation modes, selected by the presence of {@code jsonInput}:</p>
 * <ul>
 *   <li><b>HTTP</b> (default) — evaluates policies against an HTTP
 *       {@code TestRequest}, used when no {@code jsonInput} is provided.</li>
 *   <li><b>JSON</b> — evaluates policies against an arbitrary JSON payload
 *       ({@code GenericJsonInput}), used when {@code jsonInput} is provided.</li>
 * </ul>
 *
 * <p>The mode is independent of the {@link Pep} enum, which selects the API gateway type only.</p>
 */
@Slf4j
public class ValidationResource implements UiApi {

    /**
     * Key used to wrap the request object inside the OPA input structure.
     */
    private static final String REQUEST_KEY = "request";

    /**
     * Key used to wrap the top-level input object sent to OPA.
     */
    private static final String INPUT_KEY = "input";

    /**
     * Key for the payload field inside the generic JSON request structure.
     */
    private static final String PAYLOAD_KEY = "payload";

    /**
     * Key for the subject field inside the generic JSON request structure.
     */
    private static final String SUBJECT_KEY = "subject";

    /**
     * OPA data API path suffix for the is_allowed rule.
     */
    private static final String IS_ALLOWED_PATH_TEMPLATE = "%s/is_allowed";

    /**
     * Message of the {@code 400} returned for a policy that cannot be mapped to rego.
     */
    private static final String MAPPING_FAILED_TEMPLATE = "Was not able to map the policy. Reason: %s";

    /**
     * Separates the failure reasons in {@link #MAPPING_FAILED_TEMPLATE}.
     */
    private static final String FAILURE_REASON_DELIMITER = "; ";

    /**
     * Answer when OPA rejects the generated module; OPA's own error is only logged, as it exposes internals.
     */
    private static final String POLICY_NOT_LOADED_MESSAGE = "The policy could not be loaded into the policy engine.";

    @RestClient
    public PolicyApiApi opaPolicyApi;

    @RestClient
    private OpaDataApi dataApiApi;

    @Inject
    private PolicyRepository policyRepository;

    @Inject
    private OdrlMapper odrlMapper;

    @Inject
    private MappingConfiguration mappingConfiguration;

    @Inject
    private JsonLdHandler jsonLdHandler;

    @Inject
    private ObjectMapper objectMapper;

    /**
     * Validates a policy against a test input. The policy is compacted via
     * JSON-LD, translated to Rego, uploaded to OPA, evaluated, and the result
     * returned.
     *
     * <p>A present {@code jsonInput} selects the JSON evaluation context, otherwise
     * the HTTP context and {@code testRequest} are used. The policy is mapped for
     * the selected context.</p>
     *
     * @param validationRequest the request containing the policy and test input
     * @return a {@link Response} containing a {@link ValidationResponse}
     */
    @Override
    public Response validatePolicy(ValidationRequest validationRequest) {
        if (dataApiApi == null) {
            throw new UnsupportedOperationException("Policy validation is not enabled.");
        }
        String tempId = PolicyRepository.generatePolicyId();
        try {
            // the inputs carry tokens and credentials, so only the policy is logged
            log.debug("Validation policy: {}", objectMapper.writeValueAsString(validationRequest.getPolicy()));

            String compactedJson = jsonLdHandler.handleJsonLd(
                    new ByteArrayInputStream(objectMapper.writeValueAsBytes(validationRequest.getPolicy())),
                    validationRequest.getAdditionalContexts());
            log.debug("Compacted policy: {}", compactedJson);
            //default to http
            EvaluationContext evaluationContext = EvaluationContext.HTTP;
            if (validationRequest.getJsonInput() != null) {
                evaluationContext = EvaluationContext.JSON;
            }
            Map<String, Object> policyAsMap = objectMapper.readValue(
                    compactedJson, new TypeReference<Map<String, Object>>() {
                    });
            MappingResult mappingResult = odrlMapper.mapOdrl(policyAsMap, evaluationContext);
            if (mappingResult.isFailed()) {
                log.debug("The failed policy is: {}", validationRequest.getPolicy());
                throw new IllegalArgumentException(String.format(MAPPING_FAILED_TEMPLATE,
                        String.join(FAILURE_REASON_DELIMITER, mappingResult.getFailureReasons())));
            }

            Response creation = uploadRego(tempId, mappingResult.getRego(tempId));
            if (creation.getStatus() != 200) {
                log.warn("OPA rejected the policy module {}. Reason: {}", tempId, creation.readEntity(String.class));
                throw new IllegalArgumentException(POLICY_NOT_LOADED_MESSAGE);
            }

            Map<String, Object> opaInput = buildOpaInput(evaluationContext, validationRequest);
            Response dataResponse = dataApiApi.getDocumentWithPath(
                    String.format(IS_ALLOWED_PATH_TEMPLATE, tempId), opaInput, true, false, "full", false, false);
            DataResponse dataResponseObject = dataResponse.readEntity(DataResponse.class);

            ValidationResponse validationResponse = new ValidationResponse().allow(dataResponseObject.result());
            log.debug("Validation response: {}", objectMapper.writeValueAsString(validationResponse));
            if (!dataResponseObject.result()) {
                validationResponse.explanation(dataResponseObject.explanation());
            }
            return Response.ok(validationResponse).build();
        } catch (IllegalArgumentException e) {
            // The policy is what is wrong: it answers 400 with the reason, as the other resources do
            throw e;
        } catch (JsonLdError e) {
            throw new IllegalArgumentException(String.format("The policy is not valid JSON-LD. Reason: %s", e.getMessage()), e);
        } catch (Exception e) {
            log.warn("Error", e);
            throw new RuntimeException(e);
        } finally {
            removeModule(tempId);
        }
    }

    /**
     * Removes the temporary module from OPA. It must never throw: this runs when the validation has already
     * failed, and an exception here would replace the reason of that failure. OPA answers 404 for a module that was
     * never uploaded (the policy failed before), and then there is nothing to remove.
     */
    private void removeModule(String policyId) {
        try {
            Response deletion = opaPolicyApi.deletePolicyModule(policyId, false);
            if (deletion.getStatus() != 200 && deletion.getStatus() != Response.Status.NOT_FOUND.getStatusCode()) {
                log.warn("Was not able to delete the policy {}. Reason: {}", policyId, reasonOf(deletion));
            }
        } catch (WebApplicationException e) {
            if (e.getResponse().getStatus() != Response.Status.NOT_FOUND.getStatusCode()) {
                log.warn("Was not able to delete the policy {}. Status: {}", policyId, e.getResponse().getStatus());
            }
        } catch (RuntimeException e) {
            log.warn("Was not able to delete the policy {}", policyId, e);
        }
    }

    /**
     * Uploads the generated module to OPA. OPA answering 400 means it did not accept the module generated from the
     * policy, which is something the policy caused; any other failure is the service's.
     */
    private Response uploadRego(String policyId, String rego) {
        try {
            return opaPolicyApi.putPolicyModule(policyId, rego, false, false);
        } catch (WebApplicationException e) {
            if (e.getResponse().getStatus() != Response.Status.BAD_REQUEST.getStatusCode()) {
                throw e;
            }
            throw new IllegalArgumentException(
                    String.format("Cannot create policy. Reason: %s", reasonOf(e.getResponse())), e);
        }
    }

    private static String reasonOf(Response response) {
        try {
            return response.readEntity(String.class);
        } catch (RuntimeException e) {
            return "OPA did not accept the generated policy";
        }
    }

    /**
     * Builds the OPA input structure appropriate for the given evaluation context.
     *
     * <p>For {@link EvaluationContext#HTTP}:
     * {@code {"input": {"request": <testRequest>}}}</p>
     *
     * <p>For {@link EvaluationContext#JSON}:
     * {@code {"input": {"request": {"payload": <payload>, "subject": <subject>}}}}</p>
     *
     * @param evaluationContext the detected evaluation context
     * @param validationRequest the original validation request
     * @return the OPA input map
     * @throws IllegalArgumentException if the required input field is missing
     */
    private Map<String, Object> buildOpaInput(EvaluationContext evaluationContext,
                                              ValidationRequest validationRequest) {
        Map<String, Object> requestContent;

        if (evaluationContext == EvaluationContext.JSON) {
            GenericJsonInput jsonInput = validationRequest.getJsonInput();
            if (jsonInput == null || jsonInput.getPayload() == null) {
                throw new IllegalArgumentException(
                        "Policy uses JSON evaluation context (json: namespace) but no 'jsonInput' with a 'payload' "
                                + "was provided in the validation request. "
                                + "Please supply a 'jsonInput' object with at least a 'payload' field.");
            }
            Map<String, Object> jsonRequest = new HashMap<>();
            jsonRequest.put(PAYLOAD_KEY, jsonInput.getPayload());
            if (jsonInput.getSubject() != null) {
                jsonRequest.put(SUBJECT_KEY, jsonInput.getSubject());
            }
            requestContent = jsonRequest;
        } else {
            // HTTP evaluation context (default)
            if (validationRequest.getTestRequest() == null) {
                throw new IllegalArgumentException(
                        "Policy uses HTTP evaluation context but no 'testRequest' was provided in the "
                                + "validation request. Please supply a 'testRequest' object with method, host, path, etc.");
            }
            requestContent = objectMapper.convertValue(validationRequest.getTestRequest(),
                    new TypeReference<Map<String, Object>>() {
                    });
        }

        Map<String, Object> request = new HashMap<>();
        request.put(REQUEST_KEY, requestContent);
        Map<String, Object> input = new HashMap<>();
        input.put(INPUT_KEY, request);
        return input;
    }

    @Override
    public Response getMappings() {
        return Response.ok(getMappingsFromConfig()).build();
    }

    private Mappings getMappingsFromConfig() {
        Mappings mappings = new Mappings();
        Arrays.stream(OdrlAttribute.values())
                .forEach(attribute -> {
                    List<Mapping> mappingList = toMappingList(mappingConfiguration.get(attribute));
                    switch (attribute) {
                        case LEFT_OPERAND -> mappings.leftOperands(mappingList);
                        case RIGHT_OPERAND -> mappings.rightOperands(mappingList);
                        case OPERATOR -> mappings.operators(mappingList);
                        case CONSTRAINT -> mappings.constraints(mappingList);
                        case OPERAND -> mappings.operands(mappingList);
                        case ASSIGNEE -> mappings.assignees(mappingList);
                        case ACTION -> mappings.actions(mappingList);
                        case TARGET -> mappings.targets(mappingList);
                    }

                });
        return mappings;
    }

    private List<Mapping> toMappingList(NamespacedMap namespacedMap) {
        List<Mapping> mappings = new ArrayList<>();
        namespacedMap.forEach((namespace, value) -> value.entrySet()
                .stream()
                .map(regoMapEntry -> new Mapping()
                        .description(regoMapEntry.getValue().description())
                        .parameterCount(regoMapEntry.getValue().parameterCount())
                        .name(String.format("%s:%s", namespace, regoMapEntry.getKey())))
                .forEach(mappings::add));
        return mappings;
    }

}
