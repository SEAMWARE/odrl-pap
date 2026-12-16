# Implementation Plan: [PAP] A single-element rightOperand list is compacted to a string, so odrl:isNoneOf allows what it must deny

## Overview
JSON-LD compaction turns a one-element `odrl:rightOperand` array into a scalar. `OdrlMapper#mapConstraint` then renders it as a rego string, and `leftOperand in "<string>"` is never true. As a result `isNoneOf` fails open and `isAnyOf`/`anyOf` deny. The fix goes into the rego library (`rego/odrl/operator.rego`), where it also covers scalars written by hand and takes effect for policies that are already stored, because the library is served live through the bundle. A decision-level Java test then pins the full path, from policy JSON through compaction and mapping to an OPA decision.

### Decisions (made while planning)
- **Rego normalisation is the only fix.** Two alternatives were rejected:
  - `"@container": "@set"` on `odrl:rightOperand` in `compaction-context.jsonld`. It would also wrap the scalar right operand of `hasPart`/`isPartOf`/`eq`/`gt`/…, so `["x"] in leftOperand` breaks. It would also change the compacted fixtures in `JsonLdHandlerTest` and still miss scalars written by hand.
  - Wrapping in `OdrlMapper`. The mapper would need its own list of set operators, and the rego fix already makes the result correct.
  - The generated rego therefore keeps the scalar, e.g. `is_none_of_operator(x, "a")`, and the semantics are correct.
- **`isAllOf`** becomes set equality of the normalised operands. Scalar vs one-element array is then equal, and order and duplicates are ignored, matching its documented meaning "the given sets are equal". This is a small semantic widening: `["b","a"]` vs `["a","b"]` is now `true`. Changing `isAllOf` to the ODRL-spec superset semantics is out of scope.
- **Missing left operand:** a call with an undefined argument is undefined in rego, so the generated constraint fails and the request is denied. This behaviour is kept and pinned by tests (`doc/REGO.md` already promises it for `isNoneOf`).
- An array **left** operand for `isAnyOf`/`isNoneOf` (e.g. a roles list) is out of scope and unchanged.

## Steps

### Step 1: Normalise the right operand of the set operators in rego
Files: `src/main/resources/rego/odrl/operator.rego`, `src/main/resources/rego/odrl/operator_test.rego`, `doc/REGO.md`, `src/main/resources/mapping.json` (descriptions only).

1. In `operator.rego`, add one helper. Its comment is one line, in the file's `#` style. Pick a name that does not clash with a rego builtin, e.g. `operand_set`:
   - array → set of its members (`{m | some m in value}`)
   - set → unchanged
   - anything else (string, number, boolean, object, null) → `{value}`
   
   Use complete, mutually exclusive bodies (`is_array` / `is_set` / `not is_array; not is_set`). They must be exclusive so the function is never multiply defined, and above all **total**: if `operand_set(r)` were undefined for some type, `not l in operand_set(r)` would be true and `isNoneOf` would fail open, which is exactly this ticket's bug.
2. Change the operators:
   - `is_any_of_operator(l, r) if l in operand_set(r)`
   - `is_none_of_operator(l, r) if not l in operand_set(r)`
   - `is_all_of_operator(l, r) if operand_set(l) == operand_set(r)`
   
   Keep the `default … := false` lines. Update the `#` description of `isAllOf` (set equality, order-insensitive) and say for `isAnyOf`/`isNoneOf` that a single value counts as a one-element set.
3. Do not touch `has_part_operator`, `is_part_of_operator` or the other operators.
4. In `operator_test.rego`, add tests in the existing `test_<fn>_<case>` style for each operator:
   - **`is_any_of`:** `("a","a")` true, `("a",["a"])` true, `("a",["a","b"])` true; `("c","a")`, `("c",["a"])` and `("c",["a","b"])` false.
   - **`is_none_of`:** `("a","a")`, `("a",["a"])` and `("a",["a","b"])` false; `("c","a")`, `("c",["a"])` and `("c",["a","b"])` true.
   - **`is_none_of` totality guard:** non-string right operands where the left matches, each false: `(1, 1)`, `(true, true)`, `(null, null)`, `({"k":"v"}, {"k":"v"})`. These catch a gap in `operand_set`'s bodies, which the string-only cases would not.
   - **`is_all_of`:** `("a","a")`, `("a",["a"])`, `(["a"],"a")` and `(["b","a"],["a","b"])` true; `("a",["a","b"])` and `("c",["a"])` false. Keep the two existing tests.
   - **Missing left operand:** `not operator.is_none_of_operator(input.missing, ["a"])` and `not operator.is_none_of_operator(input.missing, "a")`. These document rego semantics (a call with an undefined argument is undefined, whatever the helper does); they prove nothing about this implementation. The real guard for this case is the decision-level test in Step 2.4.
   - **Regression guard:** existing `has_part`/`is_part_of` tests still pass; add `has_part_operator(["a"], "a")` true.
5. Update the `isAllOf`/`isAnyOf`/`isNoneOf` rows in the operator table of `doc/REGO.md`. Add one sentence saying that a single value is treated as a one-element list, and that this applies to already stored policies without re-saving them, since it lives in the rego library. Keep the `description` strings in `mapping.json` consistent (e.g. "Checks that both sets are equal; a single value counts as a one-element set.").

Acceptance: `opa test src/main/resources/rego` passes, including all new cases (install OPA 1.12.3 if missing: `curl -L -o opa https://openpolicyagent.org/downloads/v1.12.3/opa_linux_amd64_static && chmod +x opa`, keeping the binary outside the repo). `opa fmt --diff`/`opa check` on `operator.rego` show no errors. `./mvnw test` still passes; no expected `.rego` fixture changes, because the generated rego does not change.

### Step 2: Decision-level regression test through mapping and OPA
Files: `src/test/java/org/fiware/odrl/OdrlApiTest.java`, `src/test/java/org/fiware/odrl/OdrlTest.java` (argument source), optionally a helper for building the policy map.

1. Add a `@ParameterizedTest` to `OdrlApiTest`, modelled on `testJwtValueWithMissingClaimInLogicalConstraint`: create the policy, then query OPA with a Kong input via `queryApi.postSimpleQuery` and assert the boolean decision.
2. Build the policy as a `Map` in Java instead of adding 30 fixture files:
   - Take `examples/http/jwt-value.json` as the template.
   - The left operand is a scalar JWT claim, `"http:jwtValue": "$.iss"`. Check that `getTestJwt` sets `iss` to the given issuer; otherwise use another scalar claim it sets.
   - The operator is `{"@id": "odrl:<op>"}`.
   - `odrl:rightOperand` is the case value.
   - Send it in compact form so it passes through `JsonLdHandler`, exactly like the ticket's reproduction. Create it via `policyResource.createPolicyWithId` or the existing create helper, and wait for the module in OPA as `assertValidPolicy` does.
3. Arguments, as a `Stream<Arguments>` in `OdrlTest` with named constants:
   - Operators: `{isAnyOf, isNoneOf, isAllOf}` over the full matrix. `anyOf` maps to the same rego method as `isAnyOf`, so it gets only two rows (one allow, one deny) to prove the mapping; `@BeforeEach` restarts OPA per case, so the matrix size is CI time.
   - Right operand: `{scalar "<issuer>", ["<issuer>"], ["<issuer>", "https://other-issuer.org"]}`
   - Caller: `{JWT_TRUSTED_ISSUER, other issuer}`
   - Expected decision:
     - `isAnyOf`/`anyOf`: allow iff the caller is in the list.
     - `isNoneOf`: allow iff the caller is not in the list.
     - `isAllOf` with a scalar left operand: allow iff the list is exactly {caller}. The two-element case denies.
   
   The JWT target/path must satisfy the policy's target as in the existing jwt tests (`JWT_TARGET_PATH`).
4. Add one case without the claim, e.g. `"$.not_there"` with `isNoneOf` and `["x"]`, that must deny.
5. Optional, if cheap: add a plain-JUnit assertion in `GenericJsonValidationTest` that the ticket's JSON-context policy (`json:subjectValue`, `isNoneOf`, `["did:web:a.example.org"]`) maps to rego containing `odrl_operator.is_none_of_operator(` and the quoted DID. This documents that the scalar reaches rego and the rego library handles it.

Acceptance: `./mvnw test -Dtest=OdrlApiTest` passes. The new cases fail on `main`'s `operator.rego` (verify once by temporarily reverting Step 1 locally; do not commit the revert) and pass with Step 1. The full `./mvnw test` passes.
