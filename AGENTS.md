# ODRL PAP (Policy Administration Point)

## Overview
Quarkus service that stores ODRL policies, translates them into Rego and evaluates them in OPA. Two evaluation
contexts: HTTP (API gateway input, APISIX/Kong) and JSON (`POST /validate` with `jsonInput`, used e.g. by the
TMForum API for per-entity access decisions). A React editor + web component lives in `frontend/`.

## Tech Stack
- Language: Java 17 (Lombok), Rego v1 (`import rego.v1`)
- Build: Maven wrapper `./mvnw`; frontend: npm (Vite 7, React 19, TS 5.8)
- Framework: Quarkus 3.30.6 (REST, Panache, quarkus-openapi-generator), Titanium JSON-LD
- Test: JUnit 5 (+ `@ParameterizedTest`), Rest-Assured, TestContainers (OPA, Postgres), MockServer, `opa test`

## Project Structure
```
api/odrl.yaml                  # OpenAPI source of truth -> generated UiApi/PapApi/ServiceApi + models
src/main/java/org/fiware/odrl/
  ValidationResource.java      # POST /validate, GET /mappings; picks EvaluationContext from jsonInput presence
  ApiResource.java, PolicyResource.java, ServiceResource.java, TemplateResource.java  # CRUD (HTTP context)
  BundleResource.java          # OPA bundle: rego library + PEP helper + main policy (`allow if <id>.is_allowed`)
  exception/                   # JAX-RS ExceptionMappers -> ErrorResponse(title,status,detail,timestamp)
  jsonld/                      # JsonLdHandler (expand+compact), EvaluationContext enum {HTTP, JSON}
  mapping/
    OdrlMapper.java            # @RequestScoped, stateful: ODRL map -> MappingResult (permission/target/assignee/constraints)
    MappingResult.java         # imports + rules -> getRego(package) emits `is_allowed if { ... }`
    MappingConfiguration.java  # mapping.json: attribute -> namespace -> key -> RegoMethod
    *Mapper.java               # LeftOperand/Operator/RightOperand/Constraint key+type resolution
  rego/RegoMethod.java         # record(regoPackage, regoMethod, description); regoMethod is a String.format template
  verification/                # TypeVerifier impls (e.g. OvcConstraintVerifier)
src/main/resources/
  mapping.json                 # ODRL vocabulary -> rego package/method
  rego-resources.txt           # every rego file bundled into OPA (add new files here)
  rego/utils/{apisix,kong}.rego  # package utils.helper (HTTP input adapters; one is selected by general.pep)
  rego/utils/generic.rego      # package utils.generic (JSON input: input.request.{payload,subject})
  rego/{odrl,vc,gaia-x,tmf,json,http,dome,dspace,ngsi-ld}/  # vocabulary modules, *_test.rego beside them
src/test/java/org/fiware/odrl/
  OdrlTest.java                # shared MethodSource streams (validCombinations, jsonPolicyPaths, ...)
  OdrlApiTest.java             # @QuarkusTest + OPA testcontainer, evaluates via Kong-shaped input
  GenericJsonValidationTest.java # JSON-namespace mapping + generated-rego unit tests
  mapping/                     # per-mapper unit tests
src/test/resources/examples/<domain>/<NNNN>/  # _NNNN.json policy + NNNN.rego (reference output, NOT asserted)
frontend/                      # React SPA + <odrl-policy-editor> web component (see frontend/README.md)
```

## Build & Test
```bash
./mvnw clean package -DskipTests      # build
./mvnw test                           # unit + @QuarkusTest (needs Docker for OPA/Postgres containers)
./mvnw test -Dtest=GenericJsonValidationTest
./mvnw verify -Pit                    # integration tests
opa test src/main/resources/rego      # rego unit tests (CI uses this; install opa binary if missing)
cd frontend && npm ci && npm run lint && npm test && npm run build   # when mapping.json or api/odrl.yaml changes
```

## Key Conventions
- OpenAPI-first: change `api/odrl.yaml`, never the generated classes; frontend client via `npm run generate-api`.
- mapping.json entry: `{ "regoPackage": "pkg as alias", "regoMethod": "alias.fn(helper.x,%s)", "description" }`;
  `%s` is filled from the policy value; `RegoMethod#parameterCount` guards unfilled templates.
- Rego helper aliases in generated policies: `helper` (= utils.helper, PEP-specific), `generic` (= utils.generic).
- Rego style: `## <odrl key>` + `# description` header above each rule; `default f(x) := false` for predicates;
  JSON-path operands use `walk()` over `split(trim_prefix(path, "$."), ".")`.
  An operator's `# description` has counterparts in `mapping.json` (`description`) and in the operator table in `doc/REGO.md`.
- Java doc density: sparse. Most private methods have no Javadoc; public/complex methods carry a short Javadoc;
  constants get a one-line `/** ... */`. Match that — don't add Javadoc to untouched code.
- Constants: `private static final String ..._TEMPLATE` for format strings; no magic strings.
- Tests: prefer `@ParameterizedTest` + `@MethodSource`/`@ValueSource`; OPA-backed tests use
  `@QuarkusTestResource(OpenPolicyAgentTestResource.class)` (test config: `general.pep=kong`, H2).
- Rego tests: `test_<function>_<case> if { ... }` in `*_test.rego`, package `<pkg>_test` (CI runs OPA 1.12.3).
- Logging: Lombok `@Slf4j`. CDI: `@ApplicationScoped` / `@RequestScoped`.
- Reserved service IDs `policy`, `data`, `methods`; reserved policy ID `main`.

## Important Files
- `src/main/java/org/fiware/odrl/mapping/OdrlMapper.java` — mapPermission/mapTarget/mapAssignee/toLogicalConstraintString
- `src/main/java/org/fiware/odrl/mapping/MappingResult.java` — rego assembly
- `src/main/java/org/fiware/odrl/ValidationResource.java` — `/validate`, OPA input building (`buildOpaInput`)
- `src/main/resources/mapping.json`, `src/main/resources/rego-resources.txt`
- `src/main/resources/rego/utils/generic.rego` — JSON-context accessors (payload, subject, target, get_value)
- `src/main/resources/rego/odrl/operand.rego` — and/or/xone over arrays of evaluated terms
- `frontend/scripts/generate-default-mappings.mjs` — derives web-component default mappings from mapping.json
- `frontend/docs/policy-shapes.md` — documents mapping keys used by the editor
- `doc/REGO.md` — rego library documentation
- `.github/workflows/test.yaml` — CI: maven tests, `opa test`, frontend
