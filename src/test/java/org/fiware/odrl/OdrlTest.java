package org.fiware.odrl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.fiware.odrl.model.*;
import org.junit.jupiter.params.provider.Arguments;
import org.keycloak.common.util.KeyUtils;
import org.keycloak.crypto.AsymmetricSignatureSignerContext;
import org.keycloak.crypto.KeyUse;
import org.keycloak.crypto.KeyWrapper;
import org.keycloak.crypto.SignatureSignerContext;
import org.keycloak.jose.jws.JWSBuilder;
import org.keycloak.protocol.oid4vc.model.CredentialSubject;
import org.keycloak.protocol.oid4vc.model.VerifiableCredential;
import org.keycloak.representations.JsonWebToken;
import org.mockserver.client.MockServerClient;
import org.mockserver.model.JsonBody;

import org.openapi.quarkus.odrl_yaml.model.GenericJsonInput;

import java.net.URI;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.mockserver.model.HttpRequest.request;
import static org.mockserver.model.HttpResponse.response;

/**
 * @author <a href="https://github.com/wistefan">Stefan Wiedemann</a>
 */
public abstract class OdrlTest {

	public void mockEntity(MockServerClient mockServerClient, MockEntity mockEntity) {

		Map<String, Object> theOffering = Map.of("id", mockEntity.id(), "relatedParty",
				mockEntity.relatedParty());
		mockServerClient
				.when(
						request()
								.withPath(String.format("/productOffering/%s", mockEntity.id()))
								.withMethod("GET"))
				.respond(httpRequest ->
						response().withStatusCode(200)
								.withHeader("Content-Type", "application/json")
								.withBody(JsonBody.json(theOffering))

				);
	}

	public static HttpRequest postReq() throws JsonProcessingException {
		Headers headers = new Headers();
		headers.setAuthorization(String.format("Bearer %s", getTestJwt("issuer", List.of("test"))));

		HttpRequest http = new HttpRequest();
		http.setHeaders(headers);
		http.setId(UUID.randomUUID().toString());
		http.setMethod("POST");
		http.setPath("/entities");
		// we set the host to the current application, in order to allow mocking of responses
		http.setHost("http://localhost:1080");
		http.setBody(new ObjectMapper().readValue("{\n" +
				"      \"id\": \"urn:ngsi-ld:K8SCluster:fancy-marketplace\",\n" +
				"      \"type\": \"K8SCluster\",\n" +
				"      \"name\": {\n" +
				"        \"type\": \"Property\",\n" +
				"        \"value\": \"Fancy Marketplace Cluster\"\n" +
				"      },\n" +
				"      \"numNodes\": {\n" +
				"        \"type\": \"Property\",\n" +
				"        \"value\": \"3\"\n" +
				"      },\n" +
				"      \"k8sVersion\": {\n" +
				"        \"type\": \"Property\",\n" +
				"        \"value\": \"1.26.0\"        \n" +
				"      }\n" +
				"    }", Map.class)
		);
		return http;
	}

	protected static final String JWT_TRUSTED_ISSUER = "https://trusted-issuer.org";
	protected static final String JWT_TARGET_PATH = "/productOffering/urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6";

	public static Stream<Arguments> jwtValueMissingClaimDecisions() {
		return Stream.of(
				Arguments.of("/examples/http/jwt-value-or.json", true),
				Arguments.of("/examples/http/jwt-value-xone.json", false)
		);
	}

	protected static final String JWT_OTHER_ISSUER = "https://other-issuer.org";
	protected static final String JWT_ISSUER_CLAIM = "$.iss";
	protected static final String JWT_MISSING_CLAIM = "$.not_there";
	private static final String IS_ANY_OF = "isAnyOf";
	private static final String ANY_OF = "anyOf";
	private static final String IS_NONE_OF = "isNoneOf";
	private static final String IS_ALL_OF = "isAllOf";
	private static final List<String> TRUSTED_ISSUER_LIST = List.of(JWT_TRUSTED_ISSUER);
	private static final List<String> BOTH_ISSUERS_LIST = List.of(JWT_TRUSTED_ISSUER, JWT_OTHER_ISSUER);

	/**
	 * Claim path, set operator, right operand, caller issuer and expected decision. JSON-LD compaction turns the
	 * one-element list into a scalar, so it has to decide like the scalar.
	 */
	public static Stream<Arguments> setOperatorRightOperandDecisions() {
		return Stream.of(
				Arguments.of(JWT_ISSUER_CLAIM, IS_ANY_OF, JWT_TRUSTED_ISSUER, JWT_TRUSTED_ISSUER, true),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ANY_OF, JWT_TRUSTED_ISSUER, JWT_OTHER_ISSUER, false),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ANY_OF, TRUSTED_ISSUER_LIST, JWT_TRUSTED_ISSUER, true),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ANY_OF, TRUSTED_ISSUER_LIST, JWT_OTHER_ISSUER, false),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ANY_OF, BOTH_ISSUERS_LIST, JWT_TRUSTED_ISSUER, true),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ANY_OF, BOTH_ISSUERS_LIST, JWT_OTHER_ISSUER, true),

				Arguments.of(JWT_ISSUER_CLAIM, ANY_OF, TRUSTED_ISSUER_LIST, JWT_TRUSTED_ISSUER, true),
				Arguments.of(JWT_ISSUER_CLAIM, ANY_OF, TRUSTED_ISSUER_LIST, JWT_OTHER_ISSUER, false),

				Arguments.of(JWT_ISSUER_CLAIM, IS_NONE_OF, JWT_TRUSTED_ISSUER, JWT_TRUSTED_ISSUER, false),
				Arguments.of(JWT_ISSUER_CLAIM, IS_NONE_OF, JWT_TRUSTED_ISSUER, JWT_OTHER_ISSUER, true),
				Arguments.of(JWT_ISSUER_CLAIM, IS_NONE_OF, TRUSTED_ISSUER_LIST, JWT_TRUSTED_ISSUER, false),
				Arguments.of(JWT_ISSUER_CLAIM, IS_NONE_OF, TRUSTED_ISSUER_LIST, JWT_OTHER_ISSUER, true),
				Arguments.of(JWT_ISSUER_CLAIM, IS_NONE_OF, BOTH_ISSUERS_LIST, JWT_TRUSTED_ISSUER, false),
				Arguments.of(JWT_ISSUER_CLAIM, IS_NONE_OF, BOTH_ISSUERS_LIST, JWT_OTHER_ISSUER, false),

				Arguments.of(JWT_ISSUER_CLAIM, IS_ALL_OF, JWT_TRUSTED_ISSUER, JWT_TRUSTED_ISSUER, true),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ALL_OF, JWT_TRUSTED_ISSUER, JWT_OTHER_ISSUER, false),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ALL_OF, TRUSTED_ISSUER_LIST, JWT_TRUSTED_ISSUER, true),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ALL_OF, TRUSTED_ISSUER_LIST, JWT_OTHER_ISSUER, false),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ALL_OF, BOTH_ISSUERS_LIST, JWT_TRUSTED_ISSUER, false),
				Arguments.of(JWT_ISSUER_CLAIM, IS_ALL_OF, BOTH_ISSUERS_LIST, JWT_OTHER_ISSUER, false),

				// a missing claim leaves the call undefined, so even isNoneOf denies
				Arguments.of(JWT_MISSING_CLAIM, IS_NONE_OF, List.of("x"), JWT_TRUSTED_ISSUER, false)
		);
	}

	public static Stream<Arguments> validCombinations() throws JsonProcessingException {
		return Stream.of(
				Arguments.of(
						List.of("/examples/ngsi-ld/types/properties.json"),
						postReq(),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/gaia-x/ovc-constraint.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/productOffering/urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
								"GET",
								getGaiaXCredentialJWT("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2", "gx:LegalParticipant")),
						new MockEntity().id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2").relatedParty(List.of(new RelatedParty()))),
				Arguments.of(
						List.of("/examples/ngsi-ld/types/types.json"),
						getRequest("urn:ngsi-ld:participant:1",
								"/ngsi-ld/v1/entities/urn:ngsi-ld:Marketplace:test",
								"GET"),
						new MockEntity().id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2").relatedParty(List.of(new RelatedParty()))),
				Arguments.of(
						List.of("/examples/dome/1000/_1000.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/productOffering/urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
								"GET"),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/dome/1000/_1000.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/productOffering/urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
								"PUT"),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/dome/1000/_1000.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/productOffering/urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
								"PATCH"),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/dome/1001/_1001.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/productOffering/urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
								"GET"),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/dome/1001/_1001.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/productOffering/urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
								"PUT"),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/dome/1001/_1001.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/productOffering/urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
								"PATCH"),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/dome/1002/_1002.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/productOffering/urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
								"GET"),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/dome/1003/_1003.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/urn:ngsi-ld:button:onboard",
								"GET"),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/dome/1003/_1003.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/urn:ngsi-ld:button:onboard",
								"GET",
								List.of("onboarder"), Optional.empty()),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")))),
				Arguments.of(
						List.of("/examples/dome/1003/_1003.json"),
						getRequest("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2",
								"/urn:ngsi-ld:button:onboard",
								"GET",
								List.of("onboarder"), Optional.empty()),
						new MockEntity().id("urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
								.relatedParty(List.of(new RelatedParty().role("Owner").id("urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2"))))
		);
	}

	public static Stream<Arguments> odrlPolicies() {
		return Stream.of(
				Arguments.of(List.of("/examples/dome/1000/_1000.json", "/examples/dome/1001/_1001.json", "/examples/dome/1001-2/_1001-2.json", "/examples/dome/1002/_1002.json")),
				Arguments.of(List.of("/examples/dome/1000/_1000.json", "/examples/dome/1001/_1001.json", "/examples/dome/2001/_2001.json", "/examples/dome/2001-2/_2001-2.json", "/examples/dome/1001-2/_1001-2.json", "/examples/dome/1002/_1002.json")),
				Arguments.of(List.of("/examples/dome/1000/_1000.json", "/examples/dome/1002/_1002.json", "/examples/dome/1005/_1005.json", "/examples/dome/1004/1004.json")),
				Arguments.of(List.of("/examples/dome/2001/_2001.json", "/examples/dome/1001/_1001.json", "/examples/dome/1001-2/_1001-2.json", "/examples/dome/1002/_1002.json"))
		);
	}

	public static Stream<Arguments> odrlPolicyPath() {
		return Stream.of(
				Arguments.of("/examples/gaia-x/ovc-constraint.json"),
				Arguments.of("/examples/ngsi-ld/types/types.json"),
				Arguments.of("/examples/ngsi-ld/types/properties.json"),
				Arguments.of("/examples/dome/1000/_1000.json"),
				Arguments.of("/examples/dome/1001/_1001.json"),
				Arguments.of("/examples/dome/1001-2/_1001-2.json"),
				Arguments.of("/examples/dome/1002/_1002.json"),
				Arguments.of("/examples/dome/1003/_1003.json"),
				Arguments.of("/examples/dome/1004/1004.json"),
				Arguments.of("/examples/dome/1005/_1005.json"),
				Arguments.of("/examples/dome/2001/_2001.json"),
				Arguments.of("/examples/dome/2001-2/_2001-2.json"),
				Arguments.of("/examples/dome/2003/_2003-original.json"),
				Arguments.of("/examples/edc/compacted-edc.json")
		);
	}

	public static HttpRequest getRequest(String issuer, String path, String method, String jwt) {
		return getRequest(issuer, path, method, List.of(), Optional.of(jwt));
	}

	public static HttpRequest getRequest(String issuer, String path, String method) {
		return getRequest(issuer, path, method, List.of("reader", "onboarder"), Optional.empty());
	}

	public static HttpRequest getRequest(String issuer, String path, String method, List<String> roles, Optional<String> jwt) {
		Headers headers = new Headers();
		if (jwt.isPresent()) {
			headers.setAuthorization(jwt.get());
		} else {
			headers.setAuthorization(String.format("Bearer %s", getTestJwt(issuer, roles)));
		}
		HttpRequest http = new HttpRequest();
		http.setHeaders(headers);
		http.setId(UUID.randomUUID().toString());
		http.setMethod(method);
		http.setPath(path);
		// we set the host to the current application, in order to allow mocking of responses
		http.setHost("http://localhost:1080");
		return http;
	}

	public static String getGaiaXCredentialJWT(String organization, String credentialType) {
		CredentialSubject credentialSubject = new CredentialSubject();
		credentialSubject.setClaims("type", credentialType);
		GaiaXAddress gaiaXAddress = new GaiaXAddress().countryCode("BE-BRU");
		credentialSubject.setClaims("gx:legalAddress", gaiaXAddress);
		VerifiableCredential verifiableCredential = new VerifiableCredential();
		verifiableCredential.setId(URI.create("urn:my-id"));
		verifiableCredential.setIssuer(URI.create(organization));
		verifiableCredential.setCredentialSubject(credentialSubject);
		JsonWebToken jwt = new JsonWebToken()
				.id("myTestToken")
				.issuer(organization);
		jwt.setOtherClaims("verifiableCredential", verifiableCredential);
		SignatureSignerContext signatureSignerContext = new AsymmetricSignatureSignerContext(getRsaKey());
		return new JWSBuilder().type("JWT").jsonContent(jwt).sign(signatureSignerContext);
	}

	public static String getTestJwt(String organization, List<String> roles) {
		RolesAndDuties rolesAndDuties = new RolesAndDuties();
		rolesAndDuties.setRoleNames(roles);
		rolesAndDuties.setTarget(organization);
		CredentialSubject credentialSubject = new CredentialSubject();
		credentialSubject.setClaims("rolesAndDuties", List.of(rolesAndDuties));
		VerifiableCredential verifiableCredential = new VerifiableCredential();
		verifiableCredential.setId(URI.create("urn:my-id"));
		verifiableCredential.setIssuer(URI.create(organization));
		verifiableCredential.setCredentialSubject(credentialSubject);
		JsonWebToken jwt = new JsonWebToken()
				.id("myTestToken")
				.issuer(organization);
		jwt.setOtherClaims("verifiableCredential", verifiableCredential);
		SignatureSignerContext signatureSignerContext = new AsymmetricSignatureSignerContext(getRsaKey());
		return new JWSBuilder().type("JWT").jsonContent(jwt).sign(signatureSignerContext);
	}

	public static KeyWrapper getRsaKey() {
		try {
			KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
			kpg.initialize(2048);
			var keyPair = kpg.generateKeyPair();
			KeyWrapper kw = new KeyWrapper();
			kw.setPrivateKey(keyPair.getPrivate());
			kw.setPublicKey(keyPair.getPublic());
			kw.setUse(KeyUse.SIG);
			kw.setKid(KeyUtils.createKeyId(keyPair.getPublic()));
			kw.setType("RSA");
			kw.setAlgorithm("RS256");
			return kw;
		} catch (NoSuchAlgorithmException e) {
			throw new RuntimeException(e);
		}
	}

	/**
	 * Creates a {@link GenericJsonInput} for testing JSON evaluation with a
	 * "read" action targeting a specific resource.
	 *
	 * @param action  the action string (e.g., "read", "write")
	 * @param type    the payload type (e.g., "document")
	 * @param target  the target resource URI
	 * @return a populated {@link GenericJsonInput} instance
	 */
	public static GenericJsonInput createJsonInput(String action, String type, String target) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("action", action);
		payload.put("type", type);
		payload.put("target", target);
		payload.put("data", Map.of("status", "active", "name", "Test Document"));

		Map<String, Object> subject = new LinkedHashMap<>();
		subject.put("id", "urn:example:user:1");
		subject.put("organization", "urn:example:org:1");

		GenericJsonInput jsonInput = new GenericJsonInput();
		jsonInput.setPayload(payload);
		jsonInput.setSubject(subject);
		return jsonInput;
	}

	/**
	 * Creates a simple {@link GenericJsonInput} with only a payload (no
	 * subject), useful for testing policies that do not require identity info.
	 *
	 * @param action the action string
	 * @param target the target resource URI
	 * @return a populated {@link GenericJsonInput} with payload only
	 */
	public static GenericJsonInput createMinimalJsonInput(String action, String target) {
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("action", action);
		payload.put("target", target);

		GenericJsonInput jsonInput = new GenericJsonInput();
		jsonInput.setPayload(payload);
		return jsonInput;
	}

	/**
	 * Returns JSON example policy paths (for non-HTTP evaluation) suitable for
	 * inclusion in parameterized test streams.
	 *
	 * @return a stream of paths to JSON evaluation test policies
	 */
	public static Stream<Arguments> jsonPolicyPaths() {
		return Stream.of(
				Arguments.of("/examples/json/7001/_7001.json"),
				Arguments.of("/examples/json/7002/_7002.json"),
				Arguments.of("/examples/json/7003/_7003.json"),
				Arguments.of("/examples/json/7004/_7004.json"),
				Arguments.of("/examples/json/7005/_7005.json")
		);
	}

}
