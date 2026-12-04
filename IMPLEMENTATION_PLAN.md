# Implementation Plan: Odrl leftoperand to extract attribute value from a jwt

## Overview
Add a parameterized leftOperand `http:jwtValue` that reads a claim from the decoded bearer JWT of the incoming request. The claim is addressed by a JSON-path (`$.a.b.c`), the same way as `ovc:leftOperand` and `http:bodyValue`. The leftOperand is resolved in `OdrlMapper.getConstraint()`, which handles every constraint, logical constraint and refinement (permission, target, assignee). So adding a rego function and a mapping entry makes it usable in any kind of constraint without changes to the Java code.

Assumptions (from the analysis comment, not objected to):
- The JWT is the bearer token from the `Authorization` header, already decoded (not verified) by the PEP helpers as `helper.decoded_token_payload`. Kong and APISIX both expose it.
- Paths use the dot notation of `http:bodyValue`/`ovc:leftOperand`. Array indices are not supported.
- If the request has no token or the claim is missing, the operand is undefined, so the constraint evaluates to false (deny).

## Steps

### Step 1: Rego function and mapping entry for `http:jwtValue`
Add the leftOperand itself.

Files:
- `src/main/resources/rego/http/leftOperand.rego`: add
  ```rego
  ## http:jwtValue
  # retrieves the value of the claim at the given path from the decoded jwt of the request.
  jwt_value(token_payload, claim_path) := claim if { ... }
  ```
  Implement it the same way as `body_value`: split `trim_prefix(claim_path, "$.")` on `.`, `walk(token_payload, t)`, match `t[0] == key_array`, return `t[1]`. To avoid a third copy of the walk, you may move the shared lookup into a private helper rule in the same file and call it from `body_value` and `jwt_value`. Keep the `## key` / `# description` header lines exactly in the format `scripts/create-rego-doc.sh` parses.
- `src/main/resources/rego/http/leftOperand_test.rego`: add a `# Tests for http:jwt_value` section, following the style of the `body_value` tests: top-level claim (`$.sub`), nested claim (`$.realm_access.roles` returning an array), nested object value, missing claim (`not ...`), empty payload (`not ...`).
- `src/main/resources/mapping.json`: under `leftOperand.http`, after `bodyValue`, add
  ```json
  "jwtValue": {
    "description": "Returns the value of the claim at the given json-path (e.g. $.realm_access.roles) from the decoded bearer jwt of the http-request.",
    "regoPackage": "http.leftOperand as http_lo",
    "regoMethod": "http_lo.jwt_value(helper.decoded_token_payload, %s)"
  }
  ```
- `doc/REGO.md`: add the row `| leftOperand | http:jwtValue | jwt_value(token_payload, | retrieves the value of the claim at the given path from the decoded jwt of the request. |` to the `## http` table. Also mention `http:jwtValue` in the "Parameterized operands" intro sentence. Edit by hand: rerunning the generator script would drop the hand-written intro section.

Acceptance criteria:
- `opa test src/main/resources/rego` passes. Install OPA if it is missing, e.g. download the static `opa_linux_amd64_static` binary from the openpolicyagent.org releases.
- `./mvnw test` passes. `GET /mappings` lists `http:jwtValue` with `parameterCount: 1`, which follows automatically from `%s`.
- No changes to `rego-resources.txt` (no new file) and no changes to the Java code.

### Step 2: Mapper tests proving `http:jwtValue` works in every constraint kind
Cover the Java side with tests. Production code should not change unless a test reveals a real gap.

Files:
- `src/test/java/org/fiware/odrl/mapping/ParameterizedMappingTest.java`:
  - Generalize `leftOperands()` so it is parameterized over the operand. Add `http:jwtValue` cases next to `http:bodyValue`: plain value, `@value` object, and the two `odrl:leftOperand` reference forms that must fail. The expected fragment is `http_lo.jwt_value(helper.decoded_token_payload, "$.realm_access.roles")`. Replace the hard-coded `"http:bodyValue"` in the failure-reason assertion with an expected-operand argument.
  - Add a parameterized test (`@MethodSource`) that places `{"http:jwtValue": "$.sub"}` in each constraint position and asserts the mapping does not fail, the rego contains the resolved `http_lo.jwt_value(...)` call, and no `%s` remains. Positions: (a) permission `odrl:constraint`, (b) an `odrl:and`/`odrl:or` logical constraint, (c) a target `odrl:AssetCollection` `odrl:refinement`, (d) an assignee `odrl:PartyCollection` `odrl:refinement`. Include one case per operator shape: `odrl:eq` with a scalar, `odrl:isAnyOf` with a list rightOperand (`$.sub` in a list of subjects), and `odrl:hasPart` on an array claim (`$.realm_access.roles` has part `"admin"`). Reuse or extend the existing `createPolicy`/`permissionOf` helpers. Define the paths as named constants.
- `frontend/src/web-component/defaultMappings.test.ts`: add an assertion, alongside the existing `http:bodyValue` check, that `http:jwtValue` is present with `parameterCount` 1. No other frontend change is needed, because `ConstraintBuilder` renders the parameter field from `parameterCount`.

Acceptance criteria:
- `./mvnw test -Dtest=ParameterizedMappingTest` and `./mvnw test` pass.
- `cd frontend && npm install && npm run test:ci && npm run lint` pass.

### Step 3: User documentation and example
Document the new operand for policy authors.

Files:
- `README.md`: next to the existing `ovc:leftOperand` example (around line 247), add a short subsection with a policy that allows `GET` on a path only when the JWT claim `$.realm_access.roles` contains `admin`. Use `"http:jwtValue": "$.realm_access.roles"`, `odrl:operator` `odrl:hasPart` (`rightOperand in leftOperand`), and `odrl:rightOperand` `"admin"`. State the three assumptions from the Overview: bearer token from the Authorization header, decoded but not verified by the PAP, and dot-notation paths without array indices.
- Optionally add `src/test/resources/examples/http/jwt-value.json` with the same policy, plus a case in `ParameterizedMappingTest` that loads it and asserts it maps without failure. Do not add unreferenced example files.

Acceptance criteria:
- The README example is valid against the mapper: mapping it via `POST /validate` or a test does not fail.
- `./mvnw test` still passes.
