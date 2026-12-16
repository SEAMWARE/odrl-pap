package org.fiware.odrl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.h2.H2DatabaseTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.apache.http.HttpStatus;
import org.awaitility.Awaitility;
import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.fiware.odrl.resources.OpenPolicyAgentTestResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openapi.quarkus.opa_yaml.api.HealthApiApi;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

/**
 * Evaluates policies through {@code POST /validate} with a {@code jsonInput}, i.e. in the JSON evaluation context.
 */
@QuarkusTest
@QuarkusTestResource(OpenPolicyAgentTestResource.class)
@QuarkusTestResource(H2DatabaseTestResource.class)
public class JsonValidationApiTest extends OdrlTest {

    private static final String VALIDATE_PATH = "/validate";
    private static final String POLICY_KEY = "policy";
    private static final String JSON_INPUT_KEY = "jsonInput";
    private static final String PAYLOAD_KEY = "payload";
    private static final String SUBJECT_KEY = "subject";
    private static final String TMF_ENTITY_ID = "urn:ngsi-ld:product-offering:42";
    private static final String TMF_ENTITY_TYPE = "product-offering";
    private static final String NAMED_IDENTITY = "did:web:a.example.org";
    private static final List<String> CREDENTIAL_TYPES = List.of("VerifiableCredential", "UserCredential");
    private static final Duration OPA_POLL_INTERVAL = Duration.ofSeconds(1);
    private static final Duration OPA_READY_TIMEOUT = Duration.ofSeconds(30);

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @RestClient
    HealthApiApi healthApi;

    /**
     * The rego library reaches OPA as a polled bundle, so evaluation has to wait until the bundles are active.
     */
    @BeforeEach
    void awaitOpaBundles() {
        Awaitility.await()
                .pollInterval(OPA_POLL_INTERVAL)
                .atMost(OPA_READY_TIMEOUT)
                .until(this::bundlesActive);
    }

    @ParameterizedTest(name = "{0} with {1} -> allow={2}")
    @MethodSource("jsonValidationDecisions")
    void testJsonValidationDecision(String policy, String jsonInput, boolean expectedAllow) throws IOException {
        given()
                .contentType(ContentType.JSON)
                .body(validationRequest(policy, jsonInput))
                .when()
                .post(VALIDATE_PATH)
                .then()
                .statusCode(HttpStatus.SC_OK)
                .body("allow", equalTo(expectedAllow));
    }

    @ParameterizedTest(name = "{0}: {1} with a {2} credential, named={3} -> allow={4}")
    @MethodSource("tmfAccessPolicyDecisions")
    void testTmfAccessPolicy(String policy, String action, String country, boolean named, boolean expectedAllow)
            throws IOException {
        given()
                .contentType(ContentType.JSON)
                .body(Map.of(
                        POLICY_KEY, readExample(policy),
                        JSON_INPUT_KEY, tmfJsonInput(action, country, named)))
                .when()
                .post(VALIDATE_PATH)
                .then()
                .statusCode(HttpStatus.SC_OK)
                .body("allow", equalTo(expectedAllow));
    }

    @ParameterizedTest(name = "{0} is rejected, naming {2}")
    @MethodSource("unmappableJsonPolicies")
    void testUnmappablePolicyIsBadRequest(String policy, String jsonInput, String expectedReason) throws IOException {
        given()
                .contentType(ContentType.JSON)
                .body(validationRequest(policy, jsonInput))
                .when()
                .post(VALIDATE_PATH)
                .then()
                .statusCode(HttpStatus.SC_BAD_REQUEST)
                .body("status", equalTo(HttpStatus.SC_BAD_REQUEST))
                .body("message", containsString(expectedReason));
    }

    private Map<String, Object> validationRequest(String policy, String jsonInput) throws IOException {
        return Map.of(
                POLICY_KEY, readExample(policy),
                JSON_INPUT_KEY, readExample(jsonInput));
    }

    /**
     * A {@code jsonInput} as the TMForum API sends it; an anonymous subject carries the credential but no identity.
     */
    private static Map<String, Object> tmfJsonInput(String action, String country, boolean named) {
        Map<String, Object> payload = Map.of(
                "action", action,
                "resource", Map.of(
                        "id", TMF_ENTITY_ID,
                        "type", TMF_ENTITY_TYPE,
                        "entity", Map.of("id", TMF_ENTITY_ID)));
        Map<String, Object> credential = Map.of(
                "type", CREDENTIAL_TYPES,
                "credentialSubject", Map.of("country", country));
        Map<String, Object> subject = new HashMap<>();
        subject.put("claims", Map.of("verifiableCredential", credential));
        if (named) {
            subject.put("identity", NAMED_IDENTITY);
        }
        return Map.of(PAYLOAD_KEY, payload, SUBJECT_KEY, subject);
    }

    private Map<String, Object> readExample(String name) throws IOException {
        try (InputStream inputStream = getClass().getResourceAsStream(TMF_JSON_EXAMPLES + name)) {
            if (inputStream == null) {
                throw new IOException("Missing test resource " + TMF_JSON_EXAMPLES + name);
            }
            return OBJECT_MAPPER.readValue(inputStream, new TypeReference<>() {
            });
        }
    }

    private boolean bundlesActive() {
        try (Response response = healthApi.getHealth(true, false, List.of())) {
            return response.getStatus() == HttpStatus.SC_OK;
        } catch (WebApplicationException e) {
            return false;
        }
    }
}
