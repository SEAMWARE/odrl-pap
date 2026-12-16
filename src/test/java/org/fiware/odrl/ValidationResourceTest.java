package org.fiware.odrl;

import com.apicatalog.jsonld.JsonLdError;
import com.apicatalog.jsonld.JsonLdErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.fiware.odrl.jsonld.JsonLdHandler;
import org.fiware.odrl.mapping.MappingResult;
import org.fiware.odrl.mapping.OdrlMapper;
import org.fiware.odrl.rego.OpaDataApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openapi.quarkus.odrl_yaml.model.ValidationRequest;
import org.openapi.quarkus.opa_yaml.api.PolicyApiApi;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * What {@link ValidationResource#validatePolicy} answers when the policy is the problem: an
 * {@link IllegalArgumentException}, which the service answers as 400 with the reason, so a caller can tell a policy
 * that cannot be translated from a service that is failing (500).
 *
 * <p>A plain JUnit test: the collaborators are mocks and the resource is built by hand.</p>
 */
public class ValidationResourceTest {

    private JsonLdHandler jsonLdHandler;
    private OdrlMapper odrlMapper;
    private PolicyApiApi opaPolicyApi;
    private ValidationResource resource;

    @BeforeEach
    void setUp() throws Exception {
        jsonLdHandler = mock(JsonLdHandler.class);
        odrlMapper = mock(OdrlMapper.class);
        opaPolicyApi = mock(PolicyApiApi.class);

        resource = new ValidationResource();
        resource.opaPolicyApi = opaPolicyApi;
        inject("dataApiApi", mock(OpaDataApi.class));
        inject("odrlMapper", odrlMapper);
        inject("jsonLdHandler", jsonLdHandler);
        inject("objectMapper", new ObjectMapper());

        when(jsonLdHandler.handleJsonLd(any(InputStream.class), any())).thenReturn("{\"@type\":\"odrl:Offer\"}");
        // The temporary module is always removed, whatever happened
        Response deleted = mock(Response.class);
        when(deleted.getStatus()).thenReturn(200);
        when(opaPolicyApi.deletePolicyModule(anyString(), anyBoolean())).thenReturn(deleted);
    }

    private void inject(String field, Object value) throws Exception {
        Field target = ValidationResource.class.getDeclaredField(field);
        target.setAccessible(true);
        target.set(resource, value);
    }

    private ValidationRequest request() {
        return new ValidationRequest().policy(Map.of("@type", "odrl:Offer"));
    }

    private MappingResult mapped() {
        MappingResult result = mock(MappingResult.class);
        when(result.isFailed()).thenReturn(false);
        when(result.getRego(anyString())).thenReturn("package test");
        return result;
    }

    private WebApplicationException opaAnswering(int status, String body) {
        Response response = mock(Response.class);
        when(response.getStatus()).thenReturn(status);
        when(response.getStatusInfo()).thenReturn(Response.Status.fromStatusCode(status));
        when(response.readEntity(String.class)).thenReturn(body);
        return new WebApplicationException(response);
    }

    @Test
    @DisplayName("a policy that cannot be mapped is a bad request, with the reason")
    void unmappablePolicyIsIllegalArgument() {
        when(odrlMapper.mapOdrl(any(), any())).thenReturn(new MappingResult().addFailure("The permission does not contain an assignee."));

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> resource.validatePolicy(request()));

        assertTrue(thrown.getMessage().contains("The permission does not contain an assignee."));
    }

    @Test
    @DisplayName("OPA not finding the module to remove (404) does not hide the reason of the failure")
    void missingModuleToRemoveKeepsTheReason() {
        when(odrlMapper.mapOdrl(any(), any())).thenReturn(new MappingResult().addFailure("The permission does not contain an assignee."));
        WebApplicationException notFound = opaAnswering(404, "not found");
        when(opaPolicyApi.deletePolicyModule(anyString(), anyBoolean())).thenThrow(notFound);

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> resource.validatePolicy(request()));

        assertTrue(thrown.getMessage().contains("The permission does not contain an assignee."));
    }

    @Test
    @DisplayName("a module that OPA does not accept (400) is a bad request, with OPA's reason")
    void moduleRefusedByOpaIsIllegalArgument() {
        MappingResult mapping = mapped();
        when(odrlMapper.mapOdrl(any(), any())).thenReturn(mapping);
        WebApplicationException refusal = opaAnswering(400, "rego_parse_error");
        when(opaPolicyApi.putPolicyModule(anyString(), anyString(), anyBoolean(), anyBoolean()))
                .thenThrow(refusal);

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> resource.validatePolicy(request()));

        assertTrue(thrown.getMessage().contains("Cannot create policy"));
        assertTrue(thrown.getMessage().contains("rego_parse_error"));
    }

    @Test
    @DisplayName("OPA failing on its own (500) stays a server error")
    void opaFailureStaysServerError() {
        MappingResult mapping = mapped();
        when(odrlMapper.mapOdrl(any(), any())).thenReturn(mapping);
        WebApplicationException refusal = opaAnswering(500, "boom");
        when(opaPolicyApi.putPolicyModule(anyString(), anyString(), anyBoolean(), anyBoolean()))
                .thenThrow(refusal);

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> resource.validatePolicy(request()));

        assertFalse(thrown instanceof IllegalArgumentException);
        assertInstanceOf(WebApplicationException.class, thrown.getCause());
    }

    @Test
    @DisplayName("a policy that is not valid JSON-LD is a bad request")
    void invalidJsonLdIsIllegalArgument() throws Exception {
        when(jsonLdHandler.handleJsonLd(any(InputStream.class), any()))
                .thenThrow(new JsonLdError(JsonLdErrorCode.INVALID_LOCAL_CONTEXT));

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () -> resource.validatePolicy(request()));

        assertTrue(thrown.getMessage().startsWith("The policy is not valid JSON-LD"));
    }
}
