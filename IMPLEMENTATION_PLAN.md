# Implementation Plan: Odrl leftoperand to extract attribute value from a jwt

## Overview
Add a parameterized leftOperand `http:jwtValue` that reads a claim from the decoded bearer JWT of the incoming request. The claim is addressed by a JSON-path (`$.a.b.c`), the same way as `ovc:leftOperand` and `http:bodyValue`. The leftOperand is resolved in `OdrlMapper.getConstraint()`, which handles every constraint, logical constraint and refinement (permission, target, assignee), so a rego function and a mapping entry make it usable in every position. One Java change is still needed. A missing claim or token makes the operand undefined, and inside `odrl:and`/`odrl:or`/`odrl:xone` an undefined member makes the whole array literal, and so the whole logical constraint, undefined. Today `or([<missing claim>, true])` therefore denies. Step 2 fixes this generically in the mapper.

Assumptions (from the analysis comment, not objected to):
- The JWT is the bearer token from the `Authorization` header, already decoded (not verified) by the PEP helpers as `helper.decoded_token_payload`. Kong and APISIX both expose it.
- Paths use the dot notation of `http:bodyValue`/`ovc:leftOperand`. Array indices are not supported.
- If the request has no token or the claim is missing, the single constraint that uses the operand evaluates to false, whatever the operator. `odrl:neq` and `odrl:isNoneOf` do not permit on a missing claim, and the other members of a logical constraint are still evaluated normally. A top-level constraint already behaves this way, because an undefined expression fails the rule body. Logical constraints get this behaviour from Step 2. `jwt_value` itself stays undefined on a missing claim. It must not return a sentinel such as `null`, because `neq(null, "x")` would be true.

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
- No changes to `rego-resources.txt` (no new file) and no changes to the Java code in this step.

### Step 2: Definite `false` for undefined members of logical constraints, plus mapper tests
Make a missing claim count as a false member of `odrl:and`/`odrl:andSequence`/`odrl:or`/`odrl:xone` instead of making the whole logical constraint undefined, and prove that `http:jwtValue` works in every constraint kind.

Files:
- `src/main/java/org/fiware/odrl/mapping/OdrlMapper.java`: in `toLogicalConstraintString()`, wrap each member before adding it to the `StringJoiner`, using a named constant such as `private static final String LOGICAL_MEMBER_TEMPLATE = "true in [member_result | member_result := %s]";`. The comprehension is always defined: it is `[]` when the member is undefined, so the wrapped term is `false`. It is `true` only when the member is `true`. Top-level constraints stay unwrapped. This also fixes the same latent problem for `http:bodyValue`, `ovc:leftOperand` and every VC/token operand. Verified with OPA 1.23. With `tok := {"sub": "alice"}`, `or_operand([true in [c | c := eq_operator(body_value(tok, "$.missing"), "x")], true])` is `true` (unwrapped: undefined). The same wrapping around `n_eq_operator` on the missing claim gives `false`. With `body_value(data.nope, ...)` (no token) the wrapped member is `false`. Nested logical constraints work, because the inner one is wrapped as a member of the outer one. No Java test asserts the exact logical rendering today, and `examples/dome/1001-2/1001-2.rego` is not compared, so only the new tests are affected. Check that with `./mvnw test`.
- `src/main/resources/rego/http/leftOperand_test.rego`: add a `# Tests for http:jwt_value in logical constraints` section. It imports `data.odrl.operand` and `data.odrl.operator` and evaluates exactly the wrapped form the mapper emits, to pin the behaviour: (1) `or_operand([<eq on missing claim>, true])` is `true`; (2) `or_operand([<eq on missing claim>, false])` is `false`; (3) `and_operand([<neq on missing claim>, true])` is `false`; (4) `only_one_operand([<eq on missing claim>, true])` is `true`; (5) the no-token case, with the payload argument undefined, behaves like (1); (6) a present claim still yields `true` for a matching `eq`.
- `src/test/java/org/fiware/odrl/mapping/ParameterizedMappingTest.java`:
  - Generalize `leftOperands()` so it is parameterized over the operand. Add `http:jwtValue` cases next to `http:bodyValue`: plain value, `@value` object, and the two `odrl:leftOperand` reference forms that must fail. The expected fragment is `http_lo.jwt_value(helper.decoded_token_payload, "$.realm_access.roles")`. Replace the hard-coded `"http:bodyValue"` in the failure-reason assertion with an expected-operand argument.
  - Add a parameterized test (`@MethodSource`) that places `{"http:jwtValue": "$.sub"}` in each constraint position and asserts the mapping does not fail, the rego contains the resolved `http_lo.jwt_value(...)` call, and no `%s` remains. For the logical-constraint cases, also assert that each member is rendered in the `LOGICAL_MEMBER_TEMPLATE` form. Positions: (a) permission `odrl:constraint`, (b) an `odrl:and`/`odrl:or` logical constraint, (c) a target `odrl:AssetCollection` `odrl:refinement`, (d) an assignee `odrl:PartyCollection` `odrl:refinement`. Include one case per operator shape: `odrl:eq` with a scalar, `odrl:isAnyOf` with a list rightOperand (`$.sub` in a list of subjects), and `odrl:hasPart` on an array claim (`$.realm_access.roles` has part `"admin"`). Reuse or extend the existing `createPolicy`/`permissionOf` helpers. Define the paths as named constants.
- `frontend/src/web-component/defaultMappings.test.ts`: add an assertion, alongside the existing `http:bodyValue` check, that `http:jwtValue` is present with `parameterCount` 1. No other frontend change is needed, because `ConstraintBuilder` renders the parameter field from `parameterCount`.

Acceptance criteria:
- `./mvnw test -Dtest=ParameterizedMappingTest` and `./mvnw test` pass.
- `opa test src/main/resources/rego` passes, including the logical-constraint cases.
- `cd frontend && npm install && npm run test:ci && npm run lint` pass.

### Step 3: User documentation and example
Document the new operand for policy authors.

Files:
- `README.md`: next to the existing `ovc:leftOperand` example (around line 247), add a short subsection with a policy that allows `GET` on a path only when the JWT claim `$.realm_access.roles` contains `admin`. Use `"http:jwtValue": "$.realm_access.roles"`, `odrl:operator` `odrl:hasPart` (`rightOperand in leftOperand`), and `odrl:rightOperand` `"admin"`. State the assumptions from the Overview: the bearer token comes from the Authorization header, it is decoded but not verified by the PAP, paths use dot notation without array indices, and a missing token or claim makes that constraint false, also inside `odrl:or`/`odrl:xone`.
- Optionally add `src/test/resources/examples/http/jwt-value.json` with the same policy, plus a case in `ParameterizedMappingTest` that loads it and asserts it maps without failure. Do not add unreferenced example files.

Acceptance criteria:
- The README example is valid against the mapper: mapping it via `POST /validate` or a test does not fail.
- `./mvnw test` still passes.
