# ODRL-PAP

The ODRL-PAP allows to configure policies written in [ODRL](https://www.w3.org/TR/odrl-model/) to be consumed by
the [Open Policy Agent(OPA)](https://www.openpolicyagent.org).
Therefor it translates the ODRL in to [rego](https://www.openpolicyagent.org/docs/latest/policy-language/) equivalents
and offers them via the [bundles-endpoint](https://www.openpolicyagent.org/docs/latest/management-bundles/).
It uses the following architecture:
![architecture](./doc/odrl-pap.jpg)

- [API](#api)
- [Frontend / UI](#frontend--ui)
- [Enforcement](#enforcement)
- [Translation](#translation)
    - [mapping.json](#the-mappingjson)
- [Running the application](#running-the-application)
    - [Locally](#locally)
    - [Getting familiar with policies](#getting-familiar-with-policies)
    - [Try out some policies](#try-out-some-policies)
    - [Gaia-X ODRL-Profile](#gaia-x-odrl-profile)
    - [Reading claims from the JWT](#reading-claims-from-the-jwt-httpjwtvalue)
    - [Evaluating a JSON input](#evaluating-a-json-input-validate-with-jsoninput)
- [Configuration](#configuration)
- [Creating a native executable](#creating-a-native-executable)

## API

The ODRL-PAP offers two APIS

* the Policy-API to manage policies in ODRL: [OpenAPI](./api/odrl.yaml)
* the Bundle-API to offers bundles for OPA: [OpenAPI](./api/bundle.yaml)
    * the `methods`-bundle: It contains the rego-equivalent to certain odrl-classes.
      The [rego.methods-folder](src/main/resources/regomethods/methods) contains the initial set of methods. It can be
      overwritten by providing methods in a folder at `paths.rego`
    * the `policies`-bundle: It contains the actual policies and the `main`-policy, combining all configured policies.
      All
      request have to be evaluated against the `main` policy.
    * the `data`-bundle: Contains additional data to be taken into account for the evaluation.

## Frontend / UI

The ODRL-PAP ships with a web-based policy editor for creating and managing
policies — and reusable policy templates — without writing ODRL by hand. It runs
either as a standalone SPA or as an embeddable `<odrl-policy-editor>` web
component.

* Setup, build, embedding and configuration: [frontend/README.md](./frontend/README.md)
* End-user guide (creating policies from templates, managing templates): [frontend/docs/USAGE.md](./frontend/docs/USAGE.md)

## Enforcement

To actually enforce policies, a Policy-Enforcment-Point is required. This role can in principle be taken by any
OPA-compatible component.
We recommend (and test) the usage of [Apisix](https://apisix.apache.org/) for that. Apisix is an OpenSource API-Gateway,
that has a built-in plugin to connect OPA.
See the [it-test Apisix-Chart](./charts/apisix) for an example configuration.

Alternative options are:

* [Kong](https://konghq.com): provides an OPA-Plugin for payed-usage, format is supported by the ODRL-PAP
* [Envoy](https://www.envoyproxy.io/): Just a proxy, no API-Gateway functionality, supports OPA integration

## Translation

The translation between ODRL and Rego is based on the [mapping-file](src/main/resources/mapping.json). It contains the
mapping between evaluatable
ODRL-classes(see [OdrlAttribute.java](./src/main/java/org/fiware/odrl/mapping/OdrlAttribute.java) for all options) and a
matching rego-method.
Classes are mapped depending on their namespace and method. It allows to create domain-specific instances of
odrl-classes(see [dome rego-methods](src/main/resources/regomethods/methods) as example)
and map them to a method.

The ODRL-PAP loads an initial set of methods on startup, that can be used to create policies. Its seperated in 3 main
packages:

* [utils](./src/main/resources/rego/utils): Contains methods to access the request and its parts. Currently it supports
  the inport format of [apisix](./src/main/resources/rego/utils/apisix.rego)
  and [kong](./src/main/resources/rego/utils/kong.rego)
* [odrl](./src/main/resources/rego/odrl): Contains standard methods to work with odrl. It supports the
  classes ```action```, ```assignee```, ```leftOperand```, ```operand```, ```rightOperand```, and ```target```. Check
  the individual files for the concrete methods.
* [dome](./src/main/resources/rego/dome): In order to support the DOME use-case, a number of DOME-specific methods is
  provided. Check the individual method files for details.

See the [method-documentation](./doc/REGO.md) for all available methods, and [POLICIES.md](./doc/POLICIES.md) for how
policies are evaluated.

> **Upgrade note: several permissions are alternatives.** A request is allowed if any one permission of the policy
> allows it, and denied if none does (`default is_allowed := false`). The same holds for the policies of an `@graph`.
> Earlier versions required *all* permissions of a policy to hold. Policies saved before this version keep the old
> behaviour until they are saved again; saving a policy with more than one permission therefore widens it. On startup,
> the PAP logs a warning listing the ids of the stored policies translated by an earlier version. Review them before
> re-saving, or merge their constraints into a single permission if all of them must hold.

The set of methods can be extended by providing packages at the path configured at ```paths.rego``` in
the [application.properties](./src/main/resources/application.properties). ODRL-PAP will scan the given folder for files
with the ```.rego``` extension
and offer them as part of the policies-bundle. In case of providing packages that are already included in the defaults,
it will overwrite them with the newly provided one.

### The mapping.json

The [mapping.json](./src/main/resources/mapping.json) provides a mapping between ODRL Classes and the corresponding
rego-methods.
Its keyed by the [ODRL-Attribute](src/main/java/org/fiware/odrl/mapping/OdrlAttribute.java) and contains its (
namespaced) implementations.
The mapping needs to contain the ```regoPackage```(to be used for the import statement) containing the actual method and
the method-invocation.
To create an invocation, the input-parameters need to be taken into account. As of now, the class:

- ```operator``` requires two parameters
- ```operand``` requires one parameter
- ```assignee``` requires one parameter
- ```target```  requires one parameter
- all other require none

The parameters need to be defined with the ```%s``` placeholder. The methods can use other methods as input(f.e. from
the ```helper```) but no additional parameter replacement.

The mapping.json can be extended via a mapping file, configured at ```paths.mapping```. If provided, all contents will
be added to the default mapping. Existing keys will be overwritten, e.g. the provided one superseeds the defaults.

## Running the application

### Locally

To run the application together with OPA, start an instance of OPA via:

```shell
docker run -p 8181:8181 --network host -v $(pwd)/src/test/resources/opa.yaml:/opa.yaml  openpolicyagent/opa:1.2.0 run --server -c /opa.yaml
```

It will mount the OPA config-file under [src/test/resources/opa.yaml](/src/test/resources/opa.yaml) and start OPA at
port 8181. This config tries to
connect to the ODRL-PAP at localhost:8080, thus the container needs to be in the host-network. It will start to poll
bundles at http://localhost:8080/bundles/service/v1/<policies.tar.gz|bundles.tar.gz>

The database:

```shell
docker run -p 5432:5432 --network host -e POSTGRES_USER=postgres -e POSTGRES_PASSWORD=postgres -e POSTGRES_DB=pap postgres
```

and the application:

```shell
./mvnw compile quarkus:dev -Dquarkus.http.port=8081
```

To start it for debugging(attach to 5005), use:

```shell
./mvnw compile quarkus:dev -Dquarkus.http.port=8081 -Dsuspend
```

### Getting familiar with policies

The project aims to take [ODRL Policies](https://www.w3.org/TR/odrl-model/) and execute them using
the [Open Policy Agent](https://www.openpolicyagent.org).

In order to get familiar with the languages and tools, see [test/examples](src/test/resources/examples).

### Try out some policies

To try it out, create a policy:

```shell
curl -X PUT http://localhost:8081/policy/test  -H 'Content-Type: application/json' -d '{
    "@context": {
        "odrl": "http://www.w3.org/ns/odrl/2/",
        "dc": "http://purl.org/dc/elements/1.1/",
        "dct": "http://purl.org/dc/terms/",
        "owl": "http://www.w3.org/2002/07/owl#",
        "rdfs": "http://www.w3.org/2000/01/rdf-schema#",
        "skos": "http://www.w3.org/2004/02/skos/core#",
        "dome": "https://www.dome-marketplace.org/",
        "dome-op": "https://github.com/DOME-Marketplace/dome-odrl-profile#"
    },
    "@id": "https://dome-marketplace.org/policy/common/_1000",
    "@type": "odrl:Policy",
    "odrl:profile": "https://github.com/DOME-Marketplace/dome-odrl-profile/blob/main/dome-op.ttl",
    "odrl:permission": {
        "odrl:assigner": {
            "@id": "https://www.dome-marketplace.org/"
        },
        "odrl:target": "urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
        "odrl:assignee": "did:web:test.org",
        "odrl:action": {
            "@id": "odrl:read"
        }
    },
    "rdfs:isDefinedBy": {
        "@id": "dome:"
    }
}' 
```

The policy allows an organization "did:web:test.org" to "read"(e.g. GET) the entity "urn:ngsi-ld:product-offering:
62d4f929-d29d-4070-ae1f-9fe7dd1de5f6".

After the polling period, the policy can be tested as following:

```shell
curl -X POST http://localhost:8181/ -H 'Content-Type: application/json' -d '{
"request": {
    "method": "GET",
    "path": "urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
    "headers": {
        "authorization" : "Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICJqLUVQbXUwdUdUTmZxMDZSTGtYVllQbHpoaXI5T25MeE1sZ214RmplZjk0In0.eyJqdGkiOiJteVRlc3RUb2tlbiIsImlzcyI6ImRpZDp3ZWI6dGVzdC5vcmciLCJ2ZXJpZmlhYmxlQ3JlZGVudGlhbCI6eyJ0eXBlIjpbXSwiaXNzdWVyIjoiZGlkOndlYjp0ZXN0Lm9yZyIsImlkIjoidXJuOm15LWlkIiwiY3JlZGVudGlhbFN1YmplY3QiOnsicm9sZXNBbmREdXRpZXMiOlt7InRhcmdldCI6ImRpZDp3ZWI6dGVzdC5vcmciLCJyb2xlTmFtZXMiOlsiT3duZXIiXX1dfX19.GOesKINcyTwtkzvF9ZnZKnrNaBbzsTezrraRv6ou_Tboy9IzVmtU59o7dFxx8vHm9teuALeziqtXv4ViMTv_vnC2QcLCL9rSTfshMVeothH3SzGJ2Jb3-JUZ6Bmkpv_L5YkQCnxVBzCOnBH7Kfe3JpGwtwbI5bV0udmvyc_bXMz2SxUW9e5bYPV2WZIH06LZAk5yDPyZ4gwVKZGV1bGW-qVeI2DaQupGdeLW8ZzF4o7DGU0hhyLfuwXE6nVQUac6h8Remry1NTa99UCmSMkpICW3l8Z5kBKieek2C2mKeWu4KC5SzdTdkiG7n9_vOR7zjcfCtCuwvKdRFIcaVXN8oQ"
    }
  }
}'
```

The rule would evaluate to ```true```, thus the request is accepted. If f.e. the method is changed to ```PUT```:

```shell
curl -X POST http://localhost:8181/ -H 'Content-Type: application/json' -d '{
"request": {
    "method": "PUT",
    "path": "urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
    "headers": {
        "authorization" : "Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICJqLUVQbXUwdUdUTmZxMDZSTGtYVllQbHpoaXI5T25MeE1sZ214RmplZjk0In0.eyJqdGkiOiJteVRlc3RUb2tlbiIsImlzcyI6ImRpZDp3ZWI6dGVzdC5vcmciLCJ2ZXJpZmlhYmxlQ3JlZGVudGlhbCI6eyJ0eXBlIjpbXSwiaXNzdWVyIjoiZGlkOndlYjp0ZXN0Lm9yZyIsImlkIjoidXJuOm15LWlkIiwiY3JlZGVudGlhbFN1YmplY3QiOnsicm9sZXNBbmREdXRpZXMiOlt7InRhcmdldCI6ImRpZDp3ZWI6dGVzdC5vcmciLCJyb2xlTmFtZXMiOlsiT3duZXIiXX1dfX19.GOesKINcyTwtkzvF9ZnZKnrNaBbzsTezrraRv6ou_Tboy9IzVmtU59o7dFxx8vHm9teuALeziqtXv4ViMTv_vnC2QcLCL9rSTfshMVeothH3SzGJ2Jb3-JUZ6Bmkpv_L5YkQCnxVBzCOnBH7Kfe3JpGwtwbI5bV0udmvyc_bXMz2SxUW9e5bYPV2WZIH06LZAk5yDPyZ4gwVKZGV1bGW-qVeI2DaQupGdeLW8ZzF4o7DGU0hhyLfuwXE6nVQUac6h8Remry1NTa99UCmSMkpICW3l8Z5kBKieek2C2mKeWu4KC5SzdTdkiG7n9_vOR7zjcfCtCuwvKdRFIcaVXN8oQ"        }
  }
}
```

It evaluates to false and is denied.

### Gaia-X ODRL-Profile

As part of [Gaia-X](https://gaia-x.eu/), an [ODRL-Profile](https://gitlab.com/gaia-x/lab/policy-reasoning/odrl-verifiable-credential-ontology-mapping) focusing on Verifiable Credentials was created.
The ODRL-PAP supports the profile per default, see the [rego-mappings](./src/main/resources/rego/gaia-x). 

An example policy could be created as following:
```shell
curl -X PUT http://localhost:8081/policy/test  -H 'Content-Type: application/json' -d '{
    "@context": {
        "odrl": "http://www.w3.org/ns/odrl/2/",
        "dc": "http://purl.org/dc/elements/1.1/",
        "ovc": "https://w3id.org/gaia-x/ovc/1/",
        "rdfs": "http://www.w3.org/2000/01/rdf-schema#",
        "dome": "https://www.dome-marketplace.org/"
    },
    "@id": "https://dome-marketplace.org/policy/common/_1000",
    "@type": "odrl:Policy",
    "odrl:profile": "https://github.com/DOME-Marketplace/dome-odrl-profile/blob/main/dome-op.ttl",
    "odrl:permission": {
        "odrl:assigner": {
            "@id": "https://www.mp-operation.org/"
        },
        "odrl:target": "urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
        "odrl:assignee": "did:web:test.org",
        "odrl:action": {
            "@id": "odrl:read"
        },
        "ovc:constraint": [{
            "ovc:leftOperand": "$.credentialSubject.gx:legalAddress.gx:countrySubdivisionCode",
            "odrl:operator": "odrl:anyOf",
            "odrl:rightOperand": [
                "FR-HDF",
                "BE-BRU"
            ],
            "ovc:credentialSubjectType": "gx:LegalParticipant"
        }]
    }
}' 
```

The policy allows an organization "did:web:test.org" to "read"(e.g. GET) the entity "urn:ngsi-ld:product-offering:
62d4f929-d29d-4070-ae1f-9fe7dd1de5f6" if they are a LegalParticipant located in either "FR-HDF" or "BE-BRU".

After the polling period, the policy can be tested as following:

```shell
curl -X POST http://localhost:8181/ -H 'Content-Type: application/json' -d '{
"request": {
    "method": "GET",
    "path": "urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
    "headers": {
        "authorization" : "Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICJWX25oamp6R01ReHR2c05vdzV2anFoWWowMU9hNExEVTNfNWNQajdhWjdjIn0.eyJqdGkiOiJteVRlc3RUb2tlbiIsImlzcyI6ImRpZDp3ZWI6dGVzdC5vcmciLCJ2ZXJpZmlhYmxlQ3JlZGVudGlhbCI6eyJ0eXBlIjpbXSwiaXNzdWVyIjoiZGlkOndlYjp0ZXN0Lm9yZyIsImlkIjoidXJuOm15LWlkIiwiY3JlZGVudGlhbFN1YmplY3QiOnsiZ3g6bGVnYWxBZGRyZXNzIjp7Imd4OmNvdW50cnlTdWJkaXZpc2lvbkNvZGUiOiJCRS1CUlUifSwidHlwZSI6Imd4OkxlZ2FsUGFydGljaXBhbnQifX19.atRNw6m3-LmH09P52R37JqPjEfNX_jnjkljRrCJZPdCikHQhK6K673SS3tWNLILz9JtzRIf0ZCfonokujRne0z49CIIhrBYiA4MAh3bHDZET9PI2RKiWvx3YgPGdXKvRO1OtEhGHD1P8xQwGplUI4wyth6lY4N7_IyKfXIItidY-K5uhjQk6nyu1dPfxK2OHEQKQfb-4LgMteuOLYbw5eS7Q-Vv1hMUiYnbgk5GsyDA65r9LN1tlfSEP-ql37MmUG2SUeD0oKRK4RgL7i11QMlpGg4tJ9zDVtAP5VbFnktbioMmt9Vjq3-4-r23hUvC2mpXBwvxDveklWuZeRHfirQ"
    }
  }
}'
```

When requesting with another countryCode(f.e. "DE-BER"), it will be false:

```shell
curl -X POST http://localhost:8181/ -H 'Content-Type: application/json' -d '{
"request": {
    "method": "GET",
    "path": "urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
    "headers": {
        "authorization" : "Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICJJQ05wTDBEZ2RIcmZseFFlb3JmelVtWEtlbHlsdm9HYzVMVHhid1VabndNIn0.eyJqdGkiOiJteVRlc3RUb2tlbiIsImlzcyI6ImRpZDp3ZWI6dGVzdC5vcmciLCJ2ZXJpZmlhYmxlQ3JlZGVudGlhbCI6eyJ0eXBlIjpbXSwiaXNzdWVyIjoiZGlkOndlYjp0ZXN0Lm9yZyIsImlkIjoidXJuOm15LWlkIiwiY3JlZGVudGlhbFN1YmplY3QiOnsiZ3g6bGVnYWxBZGRyZXNzIjp7Imd4OmNvdW50cnlTdWJkaXZpc2lvbkNvZGUiOiJERS1CRVIifSwidHlwZSI6Imd4OkxlZ2FsUGFydGljaXBhbnQifX19.GwcYOc5SMpKmu8BAH_H_K_fkYGMqnF6hJcaDBp0B7lc0qU3GbjfPvqsfckpPt5ZyociMX--v8w3Ai2QdowTVOW2mIpG9C25cgl1pQjo3-2-wyjuLHYaUoSt3PjQJyR2cjvEk1sdw-Ocanng1XLOEyK9hbduskB0RoWLUMqRW-4tzxuaz8nbDjFmh8O6M4KC3qryIjvXoLMcMYV5oRYE5hjBo7j4ahJ7c7z4uqWMRw-gGau3M81kOgIfIiZHfbuAxG50wMypIgzImAGD9Bq6naq1PVCI8kq8IADIiqI0QsZkec_NdISss2ZF-UntSGM41JPT0_ohpYNkLkATBUVpzsw"
    }
  }
}'
```

### Reading claims from the JWT (http:jwtValue)

The leftOperand `http:jwtValue` reads a claim from the JWT of the request. Like `ovc:leftOperand`, it takes the
JSON-path of the claim as its value. The following policy (also available
as [example](src/test/resources/examples/http/jwt-value.json)) allows `odrl:read` on the product offering only if the
claim `realm_access.roles` of the bearer token contains `admin`:

```shell
curl -X PUT http://localhost:8081/policy/jwt-admin  -H 'Content-Type: application/json' -d '{
    "@context": {
        "odrl": "http://www.w3.org/ns/odrl/2/"
    },
    "@id": "https://mp-operation.org/policy/common/jwt-admin",
    "odrl:uid": "https://mp-operation.org/policy/common/jwt-admin",
    "@type": "odrl:Policy",
    "odrl:permission": {
        "odrl:assigner": {
            "@id": "https://www.mp-operation.org/"
        },
        "odrl:target": "urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
        "odrl:assignee": {
            "@id": "vc:any"
        },
        "odrl:action": {
            "@id": "odrl:read"
        },
        "odrl:constraint": {
            "@type": "odrl:Constraint",
            "http:jwtValue": "$.realm_access.roles",
            "odrl:operator": {
                "@id": "odrl:hasPart"
            },
            "odrl:rightOperand": "admin"
        }
    }
}'
```

`odrl:hasPart` checks that the rightOperand is contained in the leftOperand, here that `admin` is one of the roles.
A request with a token whose payload contains `"realm_access":{"roles":["admin","reader"]}` is allowed:

```shell
curl -X POST http://localhost:8181/ -H 'Content-Type: application/json' -d '{
"request": {
    "method": "GET",
    "path": "urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6",
    "headers": {
        "authorization" : "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJodHRwczovL2tleWNsb2FrLmV4YW1wbGUub3JnL3JlYWxtcy90ZXN0Iiwic3ViIjoiYWxpY2UiLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsiYWRtaW4iLCJyZWFkZXIiXX19.Rb4YQI2AGfq9OsB0ypVAVMj7CjlgQt_nBpwtEEFQCC4"
    }
  }
}'
```

With the roles `["reader"]` (token `eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJodHRwczovL2tleWNsb2FrLmV4YW1wbGUub3JnL3JlYWxtcy90ZXN0Iiwic3ViIjoiYWxpY2UiLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsicmVhZGVyIl19fQ.Fy5aHC4PXLiIZX3JkVIbW5s2YyK6ISfycYDw-hUofjs`)
the request is denied.

Things to keep in mind:
- The JWT is the bearer token of the `Authorization` header. The PAP only decodes it. It does **not** verify the
  signature and does **not** check `exp` or `nbf`. The API gateway has to verify exactly this `Authorization` token
  on every route that such a policy covers. On a route without that verification, anyone can create a token with
  any claims, e.g. `"realm_access":{"roles":["admin"]}`.
- Paths use the dot notation of `http:bodyValue` and `ovc:leftOperand` (`$.a.b.c`). A numeric segment addresses an
  array element (`$.roles.0` is the first role) or an object key of that name. A value that is not such a path,
  e.g. `$`, `$.a.` or `$.roles[0]`, is rejected with a `400` naming the operand.
- If the request has no token or the claim does not exist, the constraint using it is `false`, whatever the operator.
  `odrl:neq` or `odrl:isNoneOf` do not allow access in that case. Inside `odrl:and`, `odrl:andSequence` or `odrl:or`,
  only that member is `false` and the other members are evaluated as usual. Inside `odrl:xone`, a missing value makes
  the whole `odrl:xone` `false`. This applies to every operand whose value can be missing, for example
  `http:bodyValue` and `ovc:leftOperand`.
  See [Missing values in logical constraints](doc/POLICIES.md#missing-values-in-logical-constraints).

### Evaluating a JSON input (/validate with jsonInput)

`POST /validate` evaluates a policy without storing it. If the request contains a `jsonInput`, the policy is
translated for the JSON evaluation context and evaluated against `jsonInput.payload` and `jsonInput.subject`.
Otherwise it is evaluated against the gateway-shaped `testRequest`. The TMForum API uses the JSON context to decide
access to a single entity: the payload carries the action and the TMF entity, the subject carries the identity and
the claims of the caller.

The following policy (also available as [example](src/test/resources/examples/tmf-json/tmf-access-policy.json))
allows reading for every caller with a credential from `DE`, `AT` or `CH`, and any other action only for
`did:web:a.example.org` with such a credential:

```shell
curl -X POST http://localhost:8081/validate -H 'Content-Type: application/json' -d '{
  "policy": {
    "@context": {
      "odrl": "http://www.w3.org/ns/odrl/2/",
      "ovc": "https://w3id.org/gaia-x/ovc/1/"
    },
    "@id": "urn:example:policy:tmf-access",
    "odrl:uid": "urn:example:policy:tmf-access",
    "@type": "odrl:Policy",
    "odrl:permission": [
      {
        "odrl:action": { "@id": "odrl:read" },
        "odrl:constraint": {
          "@type": "odrl:Constraint",
          "ovc:leftOperand": "$.credentialSubject.country",
          "odrl:operator": { "@id": "odrl:isAnyOf" },
          "odrl:rightOperand": ["DE", "AT", "CH"]
        }
      },
      {
        "odrl:assignee": "did:web:a.example.org",
        "odrl:action": { "@id": "odrl:use" },
        "odrl:constraint": {
          "@type": "odrl:Constraint",
          "ovc:leftOperand": "$.credentialSubject.country",
          "odrl:operator": { "@id": "odrl:isAnyOf" },
          "odrl:rightOperand": ["DE", "AT", "CH"]
        }
      }
    ]
  },
  "jsonInput": {
    "payload": {
      "action": "use",
      "resource": {
        "id": "urn:ngsi-ld:product-offering:42",
        "type": "product-offering",
        "entity": {
          "id": "urn:ngsi-ld:product-offering:42",
          "lifecycleStatus": "Launched"
        }
      }
    },
    "subject": {
      "identity": "did:web:a.example.org",
      "claims": {
        "verifiableCredential": {
          "type": ["VerifiableCredential", "UserCredential"],
          "credentialSubject": { "country": "DE" }
        }
      }
    }
  }
}'
```

The answer is `{"allow":true}`. Without `identity`, or with a credential from `FR`, it is `{"allow":false}`. With
`"action": "read"`, a caller without `identity` is allowed as well.

How the JSON context reads the input:
- Actions compare `payload.action`. `odrl:read` and `json:read` match `read`. `odrl:use` and `json:use` match any of
  `read`, `write`, `create`, `delete`, `use` and `modify`.
- The credential for `vc:*`, `ovc:leftOperand`, `ovc:credentialSubjectType`, `dome-op:role` and
  `dome-op:currentParty`, and the claims for `http:jwtValue`, come from `subject.claims`. The credential is
  `verifiableCredential`, else `vc`. If that is an array, **only its first element is evaluated**. `subject.claims`
  and `subject.identity` are trusted as given: the caller of `/validate` has to take them from a token it verified.
  An undecoded `subject.token` is not read.
- `odrl:assignee` is compared with `subject.identity`. `odrl:target` is compared with `payload.target`, else with
  `payload.resource.id`. `tmf:*` and the `dome-op:` entity operands read `payload.resource.type` and
  `payload.resource.entity`.
- In both contexts, the built-in prefixes (`odrl`, `dome-op`, `xsd`, `json`, `dspace`, `ovc`) may be declared in the
  policy's `@context` or left out. Undeclared, they resolve to the built-in IRIs, e.g. `ovc` to
  `https://w3id.org/gaia-x/ovc/1/`.
- In the JSON context, target and assignee are optional. Without a target, the PAP does not check which entity the
  payload names, so evaluate only the policy that belongs to that entity. Without an assignee, the permission applies
  to every subject, including one without `identity`. In HTTP mode both stay mandatory.
- Because of that, a permission key the JSON context does not evaluate (e.g. a misspelled `odrl:asignee` or
  `odrl:constrant`) is rejected instead of ignored.
- The permissions of a policy are alternatives: the request is allowed if one of them allows it, and denied if
  none does. This applies to both contexts.
- `ngsild:create`, `http:path`, `http:bodyValue`, `ngsi-ld:entityType`, `ngsi-ld:entityTypeGroup`, `dome-op:relatedParty`
  and `dome-op:owner` read the HTTP request and have no JSON equivalent. In the JSON context, an action or constraint
  using them is always `false`. Use `json:payloadValue` for values in the payload.
- A policy that cannot be translated is answered with a `400` whose `message` lists every reason, e.g. an unknown key
  or an invalid json-path.

See [JSON evaluation context](doc/POLICIES.md#json-evaluation-context) for the rego side.

### JSON-LD

The policies are provided in Json-LD. In order to be properly translated, they need to be compacted, containing namespace prefixes. E.g.:
```json
{
  "@context": "http://www.w3.org/ns/odrl.jsonld",
  "assigner": "someone",
  "assignee": "someoneelse",
  "target": "my-asset",
  "uid": "my-policy",
  "permission": [...]
}
```
should become: 
```json
{
  "odrl:assigner": "someone",
  "odrl:assignee": "someoneelse",
  "odrl:target": "my-asset",
  "@id": "my-policy",
  "odrl:permission": [...]
}
```
In order to do so, the incoming policies are first expanded according to their context:
```json
{
    "http://www.w3.org/ns/odrl/2/assignee": [
      {
        "@id": "someoneelse"
      }
    ],
    "http://www.w3.org/ns/odrl/2/assigner": [
      {
        "@id": "someone"
      }
    ],
    "http://www.w3.org/ns/odrl/2/permission": [...],
    "http://www.w3.org/ns/odrl/2/target": [
      {
        "@id": "my-asset"
      }
    ],
    "@id": "my-policy"
}
```

And then compacted with the compaction-context. The default context declares the prefixes `odrl`, `dome-op`, `xsd`, `json`, `dspace` and `ovc` (see
[compaction-context.jsonld](./src/main/resources/compaction-context.jsonld)). A policy may use them without declaring
them in its own `@context`. If you set `paths.compactionContext`, your file replaces this context for both expansion
and compaction.

## Configuration

Since the [Quarkus Framework](https://quarkus.io) is used, its standard configuration methods can be used.
See [https://quarkus.io/guides/config](https://quarkus.io/guides/config) for a detailed documentation.

The most important parameters are listed in the table below:

| Property                         | Env-Var                          | Description                                                                                                                                                                   | Default                              |
|----------------------------------|----------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------|
| general.organization-did         | GENERAL_ORGANIZATION_DID         | Did of the organization running the pap. Is used for evaluating roles in the DOME use-case(see [dome-op:role](./src/main/resources/rego/dome/leftOperand.rego))               |  null                                |
| general.pep                      | GENERAL_PEP                      | The PEP to be supported. Will decide about the input format used for the policies. Currently ```apisix``` and ```kong``` are supported.                                       | ```apisix```                         |
| quarkus.datasource.username      | QUARKUS_DATASOURCE_USERNAME      | Username to be used for connecting the database.                                                                                                                              | ```postgres```                       |
| quarkus.datasource.password      | QUARKUS_DATASOURCE_PASSWORD      | Password to be used for connecting the database.                                                                                                                              | ```postgres```                       |
| quarkus.datasource.jdbc.url      | QUARKUS_DATASOURCE_JDBC_URL      | Connection string to the DB, only postgres is supported at the moment.                                                                                                        | jdbc:postgresql://localhost:5432/pap |
| paths.mapping                    | PATHS_MAPPING                    | Path to an additional mapping.json                                                                                                                                            | null                                 |
| paths.rego                       | PATHS_REGO                       | Path to additional rego packages.                                                                                                                                             | null                                 | 
| quarkus.rest-client.opa_yaml.url | QUARKUS_REST_CLIENT_OPA_YAML_URL | Address of the OpenPolicyAgent to be used for validation. Its recommended to not use the same instance as for policy evaluation to not conflict wiht the actual evaluation,   | http://localhost:8181                |

## Test

API Tests can be executed via:

```shell
  mvn clean test
```

It will spin-up OPA and [MockServer](https://www.mock-server.com/) to test policy creation through the ODRL-PAP.

The IT-Tests are intended to be as close to a production environment as possible. Therefor, create the (native) image
first:

```shell
  mvn clean package -Dnative -Dquarkus.container-image.build=true
```

The image will automatically be copied to the k3s-cluster, running the tests. Start the tests via:

```shell
  mvn clean install -Pk8s-it
```

The test will spin up a k3s-cluster, with the ODRL-PAP, an instance of OPA, a MockServer to provide the request target
and [Apisix](https://apisix.apache.org/) as the Policy-Enforcement-Point.
If you want to use such environment for development, use:

```shell
  mvn clean install -Pdev
```

## Creating a native executable

> :warning: If you add any rego-resource, execute ```./scripts/create-rego-resource-list.sh``` first. It updates the
> list
> of rego-resource, so that the native application can access them properly.

You can create a native executable using:

```shell script
./mvnw package -Dnative
```

Or, if you don't have GraalVM installed, you can run the native executable build in a container using:

```shell script
./mvnw package -Dnative -Dquarkus.container-image.build=true
```

You can then execute your native executable with: `./target/odrl-poc-1.0.0-SNAPSHOT-runner`

If you want to learn more about building native executables, please consult https://quarkus.io/guides/maven-tooling.