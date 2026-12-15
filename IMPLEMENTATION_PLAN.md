# Implementation Plan: [PAP] JSON evaluation mode cannot express the TMForum API access policies

## Overview
Make `POST /validate` with `jsonInput` (EvaluationContext.JSON) able to express the TMForum per-entity access
policies. The mapper becomes evaluation-context-aware: a `mapping.json` entry can carry a JSON-mode rego method, so the
existing `vc:`/`ovc:`/`odrl:`/`tmf:` vocabulary, the `http:jwtValue` claim operand, and the `dome-op:` actions,
credential operands and entity operands (`relatedParty_role`, `validFor_*`) resolve against
`input.request.{payload,subject}`. HTTP-only: `ngsild:create`, and `dome-op:relatedParty`/`owner`, which fetch the entity
over HTTP from the request path. The plan also or-s permissions with a default deny, makes target and assignee optional
in JSON mode, and returns mapping failures as `400`. Logical operands that tolerate an undefined member are already on
`main` (PR #72); Step 7 only verifies them in JSON mode.

### Baseline: `main` after PR #72 (e13f164)
`ticket-214/work` was cut from a8ff14c and does not yet contain PR #72 (`http:jwtValue`). That PR changes code this plan
builds on, so Step 1 starts by merging `origin/main` into the work branch. What PR #72 already provides:
- `RegoMethod(regoPackage, regoMethod, description, parameterPattern)`: four components, plus 2- and 3-arg constructors.
  `parameterPattern` restricts the accepted parameter. The path operands (`http:bodyValue`, `http:jwtValue`,
  `ovc:leftOperand`, `json:payloadValue`, `json:subjectValue`) require a dot-notation path.
- `OdrlMapper#formatWithParameter(OdrlAttribute, type, RegoMethod, parameter)`: checks the pattern (a `MappingException`
  otherwise) and renders the value through `RegoString.quote`. Left operands, targets and assignees already use it.
- `http:jwtValue` → `http_lo.jwt_value(helper.decoded_token_payload, %s)`, with the path lookup in the private
  `http_lo._value_at_path`. Commit 18a4eb4 deliberately keeps that lookup private to `http.leftOperand`.
- Undefined-safe logical members: `OdrlMapper.LOGICAL_MEMBER_TEMPLATE = "true in [member_result | member_result := %s]"`
  wraps each member of `and`/`andSequence`/`or`. `xone` is deliberately not wrapped, so a missing value makes the whole
  `xone` false (`doc/REGO.md` "Missing values in logical constraints").
- Merge conflict to expect: `main` modified `CLAUDE.md`, and this plan's PR replaces it with `AGENTS.md`. Keep
  `AGENTS.md`, delete `CLAUDE.md`, and carry over `main`'s two new conventions (`parameterPattern`, `RegoString.quote`).
  Step 9 records them in AGENTS.md.

### Design decisions (apply to all steps)
- **Context-aware mapping, not rego fallbacks.** The mapper is told the `EvaluationContext`. `RegoMethod` gets an
  optional `jsonRegoMethod`, used in JSON mode when present and falling back to `regoMethod` otherwise. HTTP output stays
  byte-for-byte the same as today, apart from the deliberate change in Step 2. `utils/apisix.rego` and
  `utils/kong.rego` (`utils.helper`) are not changed, so gateway evaluation cannot pick up JSON-mode values by accident.
- **Context selection stays as it is.** `jsonInput` present means JSON, otherwise HTTP. The documentation is corrected
  to match, and the dead `pap:evaluationContext` detection is removed.
- JSON-mode accessors live in `src/main/resources/rego/utils/generic.rego` (alias `generic`).
- **Undefined-safe logical operands come from `main`.** `LOGICAL_MEMBER_TEMPLATE` (PR #72) already turns an
  undefined `and`/`andSequence`/`or` member into `false`, and keeps `xone` false whenever a value is missing. This plan
  adds no wrapper of its own and does not change the `xone` rule.
- **One parameter pattern per entry.** `parameterPattern` applies to `regoMethod` and `jsonRegoMethod` alike, so a
  policy that is valid in one context is valid in the other.
- **Target and assignee become optional in JSON mode only.** In HTTP mode they stay mandatory, so that a mistyped key
  cannot silently widen a gateway policy.

## Steps

### Step 1: Evaluation-context-aware mapping infrastructure + context-selection docs
Lay the groundwork for the later steps. Do not change the vocabulary in this step.
- First merge `origin/main` (PR #72) into the work branch and resolve the `CLAUDE.md`/`AGENTS.md` conflict as described
  under "Baseline". `./mvnw test` must be green before any change of this step.
- `src/main/java/org/fiware/odrl/rego/RegoMethod.java`:
  - Add an optional fifth record component `jsonRegoMethod`, after `parameterPattern`. It is nullable and absent from
    most `mapping.json` entries, so Jackson must tolerate the missing field.
  - Keep the 2-, 3- and 4-arg constructors, so existing callers and tests compile unchanged.
  - Add `RegoMethod forContext(EvaluationContext)`. It returns a copy whose `regoMethod` is `jsonRegoMethod` when the
    context is JSON and `jsonRegoMethod` is non-null; otherwise it returns `this`. The copy keeps `parameterPattern`,
    so `formatWithParameter` validates JSON-mode parameters the same way.
  - Annotate the new component `@JsonInclude(NON_NULL)` so that `/mappings` and anything else serializing `RegoMethod`
    are unchanged.
  - Invariant: a `jsonRegoMethod` must have the same `parameterCount()` as its `regoMethod`. `/mappings`
    (`ValidationResource#getMappingsFromConfig`) and `frontend/scripts/generate-default-mappings.mjs` derive the count
    from `regoMethod` only, and the editor uses it to decide whether to ask for a value. Add a unit test
    (e.g. `mapping/MappingConfigurationArityTest.java`) that loads the real `mapping.json` and asserts equal arity for
    every entry that has an override. It passes trivially now and guards Steps 4, 5 and 8.
- `src/main/java/org/fiware/odrl/mapping/OdrlMapper.java`:
  - Add `mapOdrl(Map<String,Object> policy, EvaluationContext context)` and store the context in a field.
  - The existing `mapOdrl(policy)` delegates with `EvaluationContext.HTTP`.
  - Route every lookup through `getFromConfig(...)`, which applies `forContext`. Also route the lookups made by
    `LeftOperandMapper`, `ConstraintMapper` and `RightOperandMapper#getMethod` when OdrlMapper uses their
    `RegoMethod`, e.g. `constraintMapper.getMethod(...)` in `getConstraint`. Apply `forContext` at those call sites.
  - Hand `formatWithParameter` the context-resolved `RegoMethod`, never the raw entry.
- `src/main/java/org/fiware/odrl/ValidationResource.java`:
  - Compute `evaluationContext` before mapping (it already does) and pass it to `mapOdrl`.
  - Fix the class and method Javadoc: the mode is chosen by the presence of `jsonInput`, and
    `JsonLdHandler#detectEvaluationContext` does not exist.
- `src/main/java/org/fiware/odrl/jsonld/EvaluationContext.java`: correct the Javadoc to say the same.
- `src/main/java/org/fiware/odrl/jsonld/JsonLdHandler.java`: delete the unused private `hasJsonEvaluationContext`
  together with any constants that only it uses.
- `api/odrl.yaml`: reword the `ValidationRequest` / `jsonInput` / `testRequest` descriptions. "The policy's JSON-LD
  context determines …" becomes "`jsonInput` selects JSON evaluation; otherwise `testRequest` is used". This changes
  descriptions only, so the generated code is unchanged.
- Tests in `GenericJsonValidationTest` or a new `mapping/EvaluationContextMappingTest.java`, parameterized: with a test
  `MappingConfiguration` that has an entry with and without `jsonRegoMethod`,
  - JSON mode emits the JSON method,
  - HTTP mode emits the default,
  - JSON mode without an override falls back to the default.
- Acceptance: `./mvnw test` is green. Existing `.rego` output for HTTP is unchanged.

### Step 2: Permissions are alternatives; default deny
Fixes ticket item 5 and the first bullet of item 8.
- `src/main/java/org/fiware/odrl/mapping/MappingResult.java`:
  - Replace the single `Set<String> rules` with an ordered list of rule groups (`List<LinkedHashSet<String>>`).
  - Add `startRuleGroup()`. `addRule` appends to the current group and creates the first group lazily.
  - `getRego` emits `default is_allowed := false` (as a named constant) followed by one `is_allowed if { … }` block per
    non-empty group.
  - Make imports ordered: a `TreeSet`, or a `LinkedHashSet` seeded with the defaults.
  - Remove the stale `// set default allow := false` comment.
- `OdrlMapper#mapPermission`: call `mappingResult.startRuleGroup()` before mapping each permission, including each
  permission of each `@graph` policy. Every permission becomes one alternative.
- `ValidationResource`: `result()` is now always defined, so check that the `DataResponse` handling does not need a null
  guard. Remove a guard if one exists only for this case.
- Update the Java tests that assert on `getRego()` (e.g. `GenericJsonValidationTest`
  `testMapperGeneratesCorrectRego*`).
- Regenerate the reference `src/test/resources/examples/**/NNNN.rego` files to the new shape. They are not asserted,
  but they must stay truthful.
- New parameterized unit test:
  - a policy with two permissions (`json:read` + constraint A, `json:use` + constraint B) yields two `is_allowed`
    blocks plus the `default` line;
  - a single permission yields one block.
- OPA-backed check in `OdrlApiTest` or the Step 3 test class, if it already exists: a two-permission policy is allowed
  when only one permission holds.
- `BundleResource` builds `allow if <id>.is_allowed`. This stays correct with the default rule; verify that the
  existing `OdrlApiTest` still passes.

### Step 3: Mapping failures answer 400 with reasons; JSON `/validate` API test harness
Fixes ticket item 8, third bullet.
- No new exception type or mapper. `ValidationResource#validatePolicy` already throws
  `IllegalArgumentException("Was not able to map the policy. Reason: ...")` on `mappingResult.isFailed()`, and
  `exception/IllegalArgumentExceptionHandler` already maps it to `400` with
  `ErrorResponse(error, status, message, timestamp)`. The wrong status comes from
  `catch (Exception e) { throw new RuntimeException(e); }`, which hides that exception from its mapper.
- `ValidationResource#validatePolicy`:
  - Rethrow `IllegalArgumentException` and `WebApplicationException` unchanged (a `catch` for them ahead of the generic
    one), so their mappers apply. Keep the generic wrap for anything else, and keep the `finally` cleanup.
  - Make sure the `isFailed()` message joins all failure reasons.
  - First reproduce the current `404` in a test to confirm which path produces it.
- `OdrlMapper`: catch `IllegalFormatException` (e.g. `MissingFormatArgumentException`) wherever a mapping template is
  formatted, and record it as a mapping failure that names the offending key, instead of letting it escape. Put the
  catch in `main`'s existing `formatWithParameter` (it already names attribute and key and throws `MappingException`),
  and route any remaining direct `String.format(regoMethod.regoMethod(), …)` through it. Do not add a second helper.
  _Done as:_ the single catch lives in a private `formatTemplate(attribute, type, regoMethod, Object...)`, which
  `formatWithParameter` calls after its pattern check. Operator, operand and constraint templates take several unquoted
  arguments and so cannot use `formatWithParameter` itself. `MappingResult#addFailure` no longer re-formats a reason
  given without parameters: a reason containing `%` (a template, or a value from the policy) used to throw again.
- New `src/test/java/org/fiware/odrl/JsonValidationApiTest.java`:
  - `@QuarkusTest` with `OpenPolicyAgentTestResource` and the H2 resource, following `OdrlApiTest`.
  - Posts `ValidationRequest`s with `jsonInput` to `/validate` via Rest-Assured.
  - Add a parameterized `MethodSource` of (policy resource, jsonInput resource, expected allow) to `OdrlTest`, with
    fixtures under `src/test/resources/examples/tmf-json/`.
  - Seed it with the ticket's "what currently works" policy (named identity allowed, other identity denied, at `read`
    and `use`) and an unmappable policy that must return `400` with the reason in the `ErrorResponse` `message` field.
  - Later steps extend this harness.

### Step 4: Verifiable credentials and JWT claims in JSON mode (blocker)
Fixes ticket item 1, and makes `http:jwtValue` (PR #72) work with `jsonInput`. Its `regoMethod` reads
`helper.decoded_token_payload`, which is built from the gateway's `Authorization` header and is undefined for
`jsonInput`. Without an override, every `http:jwtValue` constraint denies in JSON mode.
- `src/main/resources/rego/utils/generic.rego`. Both rules use `else` chains, so they never conflict.
  - Add `decoded_token_payload`, the JSON-mode equivalent of `helper.decoded_token_payload`:
    1. `subject.claims`, if it is an object (the caller already decoded the token);
    2. otherwise `io.jwt.decode(token)[1]`, where `token` is `subject.token` with a `Bearer `/`bearer ` prefix
       removed, as in `utils/kong.rego`.

    As at the gateway, the token is only decoded; the signature, `exp` and `nbf` are not checked. Say in the rule header
    that the caller of `/validate` must verify it.
  - Add `verifiable_credential`, read from `decoded_token_payload`: `.verifiableCredential`, else `.vc` (the order
    `utils/kong.rego` and `utils/apisix.rego` use). If the value is an array, take the first element; if it is an
    object, take it as is. Document the "first credential only" limitation in the rule header.
- Add `src/main/resources/rego/utils/generic_test.rego` with these cases:
  - `decoded_token_payload` from `claims`, from a `Bearer` token, from an unprefixed token, and absent;
  - `verifiable_credential` from `verifiableCredential` and from `vc`, each as an object and as an array, and absent.

  `*_test.rego` files are not listed in `rego-resources.txt`; only new non-test modules must be registered there.
- `mapping.json` `leftOperand.http.jwtValue`:
  - add `jsonRegoMethod` `http_lo.jwt_value(generic.decoded_token_payload, %s)`. It stays in the entry's package
    (`http.leftOperand as http_lo`), takes one parameter like its `regoMethod`, and is checked by the entry's
    `parameterPattern`;
  - append to its `description`: "With jsonInput, the claims are read from subject.claims, else from the decoded
    subject.token."
- `src/main/resources/mapping.json`: add a `jsonRegoMethod` to each of these, replacing `helper.verifiable_credential`
  with `generic.verifiable_credential` and `helper.organization_did` with `generic.organization_did`:
  - `leftOperand.vc.role`, `leftOperand.vc.currentParty`, `leftOperand.vc.type`;
  - `leftOperand.ovc.leftOperand`;
  - `constraint.ovc.credentialSubjectType`;
  - any other entry referencing `helper.verifiable_credential` (grep).
- `json:subjectValue` / `json:payloadValue` (`rego/json/leftOperand.rego`, `generic.get_value`,
  `generic.get_subject_value`) and `http_lo._value_at_path` (`http:bodyValue`, `http:jwtValue`): make
  `$.claims.vc.0.credentialSubject.country` address array elements by comparing
  the walked path as strings, not by converting `key_array`:
  `[sprintf("%v", [p]) | some p in walked_tuple[0]] == key_array`. Do not turn digit segments into numbers: that
  would break paths through objects with numeric-string keys (`$.codes.0` on `{"codes": {"0": …}}`), which match
  today. Every path that matches today still matches, because object keys are strings already. Make the change in
  each package's own walk: inside `generic.rego`, factor `get_value`/`get_subject_value` into one private
  `_value_at_path`, but do not import a walk across packages, because `main` (18a4eb4) keeps the http one private to
  `http.leftOperand` on purpose. Add rego tests (`rego/json/leftOperand_test.rego`, `rego/utils/generic_test.rego`,
  `rego/http/leftOperand_test.rego`): array index, numeric-string object key, plain path, missing path. The existing
  `jwt_value` tests must keep passing unchanged.
- Tests:
  - mapper unit tests (parameterized): JSON mode emits `generic.verifiable_credential` for each entry above and
    `http_lo.jwt_value(generic.decoded_token_payload, "$.realm_access.roles")` for `http:jwtValue`. HTTP mode is
    unchanged; `ParameterizedMappingTest`'s `JWT_VALUE_TEMPLATE` cases must pass as they are. A path that does not
    match `parameterPattern` (e.g. `$.roles[0]`) is rejected in JSON mode as well;
  - `JsonValidationApiTest`: an `ovc:leftOperand` `$.credentialSubject.country` `odrl:isAnyOf` `["DE","AT","CH"]`
    policy is allowed for a DE credential, denied for FR, and denied without a credential;
  - one `vc:type` case;
  - `JsonValidationApiTest`: `"http:jwtValue": "$.realm_access.roles"` `odrl:hasPart` `"reader"` is allowed when
    `subject.claims.realm_access.roles` contains `reader` and when the same claim comes in a `Bearer` `subject.token`.
    It is denied for other roles and denied without claims or token. One case puts it in an `odrl:or` together with
    a true member and no token, and expects allow, matching `main`'s `OdrlApiTest#testJwtValueWithMissingClaimInLogicalConstraint`.
- Run the frontend checks (`npm test`, `npm run build:component`) because `mapping.json` changed. The default-mappings
  generator must tolerate or strip `jsonRegoMethod` (`frontend/scripts/generate-default-mappings.mjs`).

### Step 5: Assignee and target resolve in JSON mode
Fixes ticket items 2 and 3.
- `generic.rego`:
  - add `identity := subject.identity`;
  - change `target` to `payload.target`, else `payload.resource.id` (`else` chain). `payload.target` stays first, so
    existing payloads that carry both fields keep matching on `target`; TMF payloads without `target` resolve to the
    resource id.
- `mapping.json`:
  - `assignee.json.assignee` → `odrl_assignee.is_user(generic.identity,%s)`;
  - `assignee.odrl.assignee`: add `jsonRegoMethod` `odrl_assignee.is_user(generic.identity,%s)`;
  - `target.odrl.target` and `target.odrl.uid`: add `jsonRegoMethod` `odrl_target.is_target(generic.target,%s)`;
  - `target.json.payloadTarget` becomes a **deprecated alias of `json:target`**: `regoMethod`
    `odrl_target.is_target(generic.target,%s)`, one parameter (fixes the arity bug). Real path semantics are not
    possible here, because a string target carries a single value (the id) and has no slot for a path. Path-based
    matching stays available as a constraint (`json:payloadValue`). Change its `description` to
    "Deprecated alias of json:target: checks that the payload's target field (or, if absent, its resource id) is
    equal to the given id." The key stays, because the frontend uses it (`src/utils/target.ts`, `PolicyBuilder.target.test.tsx`).
  - Update the `target.json.target` description to mention `target` first, then `resource.id` as the fallback.
- `OdrlMapper#mapStringTarget` / `mapStringAssignee`: these already go through `formatWithParameter` (PR #72); with
  Step 3's catch, a template whose arity does not match fails as a mapping failure.
- Update `frontend/docs/policy-shapes.md`: the `json:payloadTarget` row (new template, marked as a deprecated alias of
  `json:target`), and remove the note on line ~63 about the arity bug.
- Tests:
  - `GenericJsonValidationTest` target and assignee parameterized sources;
  - rego tests for `generic.identity` / `generic.target`: `target` only, `resource.id` only, both (resolves to
    `target`), neither (undefined);
  - `JsonValidationApiTest`: `odrl:assignee: "did:web:a.example.org"` is allowed for that identity and denied for
    another; `odrl:target: "urn:ngsi-ld:product-offering:42"` matches `$.resource.id` and is denied for another id.

### Step 6: Target and assignee optional in JSON mode
Fixes ticket item 4.
- `OdrlMapper#mapPermission`: when the context is JSON, a missing target or assignee is no longer a failure, and
  `mapTarget` / `mapAssignee` are skipped. The implicit meaning is "the entity carrying the policy" / "any subject".
  In HTTP mode, keep the current failures and messages unchanged.
- Document the behaviour in the `ValidationRequest.jsonInput` description in `api/odrl.yaml`, and in the Javadoc of
  `mapPermission` (one line).
- Tests:
  - parameterized mapper test of (context, has target, has assignee) → failed? (HTTP fails when either is missing,
    JSON never fails);
  - `JsonValidationApiTest`: an action-plus-constraint-only policy evaluates correctly, without the AssetCollection
    workaround.

### Step 7: Undefined-safe logical constraints in JSON mode (verify `main`'s behaviour)
Fixes ticket item 6. The fix itself is already on `main` (PR #72, see "Baseline"): `LOGICAL_MEMBER_TEMPLATE` turns an
undefined `and`/`andSequence`/`or` member into `false`, and `xone` stays false while any value is missing. This step
adds no wrapper of its own, so the template, the `xone` rule and the existing operand tests stay as they are.
- `JsonValidationApiTest`: the ticket's anonymous-read `odrl:or` policy (`$.action == read` OR
  `$.identity isAnyOf [...]`):
  - allowed for an anonymous read;
  - allowed for a named `use`;
  - denied for an anonymous `use`.
- `JsonValidationApiTest`: an `odrl:xone` with a missing JSON-mode value is denied, even when the other member is true.
  This pins `main`'s documented `xone` rule for `jsonInput`.
- If an earlier step's JSON-mode left operand turns out to be undefined-safe only through this wrapper, add a
  `generic_test.rego` case for it in the same style as `rego/odrl/operand_test.rego` (`true in [member_result | …]`).
- Confirm that `OdrlApiTest` (HTTP, Kong) still passes.

### Step 8: `tmf:` vocabulary and the core actions in JSON mode
Fixes ticket item 7. Also gives the core `odrl:` actions (and the `dome-op:` actions that reuse them) a JSON override:
without one they call `odrl_action.is_*(helper.http_part)`, which is undefined on `jsonInput`, so a policy written
with the standard `odrl:read`/`odrl:use` silently always denies.
- `rego/tmf/leftOperand.rego`:
  - add `resource_type_from_payload(payload) := payload.resource.type`;
  - make `life_cycle_status(entity)` accept both `lifecycleStatus` (TMF v4/v5 field name) and `lifeCycleStatus` via
    an `else` chain, keeping HTTP behaviour.
- `generic.rego`: add `resource_entity := payload.resource.entity`.
- `mapping.json`:
  - `leftOperand.tmf.resource`: `jsonRegoMethod` `tmf_lo.resource_type_from_payload(generic.payload)`;
  - `leftOperand.tmf.lifecycleStatus`: `jsonRegoMethod` `tmf_lo.life_cycle_status(generic.resource_entity)`;
  - `action.tmf.create`: `jsonRegoMethod` `tmf_action.is_creation_from_payload(generic.payload)`. The entry's
    `regoPackage` is `tmf.action as tmf_action` and there is no per-context package, so the JSON method must stay in
    that package; a `json_action.*` call would leave an unresolved alias. No Java change and no `jsonRegoPackage`.
- `rego/tmf/action.rego`: add `## tmf:create` header rule
  `default is_creation_from_payload(payload) := false` / `is_creation_from_payload(payload) if payload.action == "create"`.
- Core actions. The same rule applies: each JSON method stays in its entry's `regoPackage` (`odrl.action as
  odrl_action`, `dome.action as dome_action`), so the new rules live in those modules.
  - `rego/odrl/action.rego`: add `is_read_from_payload`, `is_modification_from_payload`, `is_deletion_from_payload` and
    `is_use_from_payload`, each with a `## odrl:<action>` header and `default …(payload) := false`. read, delete and
    use delegate to `data.json.action` (`is_read`/`is_delete`/`is_use`; `use` = any action), so the two vocabularies
    cannot drift. modify matches `payload.action in {"modify", "write"}`, mirroring HTTP, where `dome-op:write` and
    `odrl:modify` both map to `is_modification`.
  - `rego/dome/action.rego`: add `## dome-op:create` `default is_creation_from_payload(payload) := false` /
    `is_creation_from_payload(payload) if payload.action == "create"`.
  - `mapping.json` `jsonRegoMethod`s, all one parameter like their `regoMethod`:
    - `action.odrl.read`, `action.dome-op.read` → `odrl_action.is_read_from_payload(generic.payload)`;
    - `action.odrl.modify`, `action.dome-op.modify`, `action.dome-op.write` →
      `odrl_action.is_modification_from_payload(generic.payload)`;
    - `action.odrl.delete` → `odrl_action.is_deletion_from_payload(generic.payload)`;
    - `action.odrl.use` → `odrl_action.is_use_from_payload(generic.payload)`;
    - `action.dome-op.create` → `dome_action.is_creation_from_payload(generic.payload)`.
  - `action.ngsild.create` stays HTTP-only: NGSI-LD requests go through the gateway, not `jsonInput`. Note this in its
    `description`.
- DOME entity operands. In JSON mode they must read `generic.resource_entity` (the TMF entity), not `helper.entity`.
  - `rego/dome/leftOperand.rego`:
    - add `## dome-op:relatedParty_role` `related_party_roles(entity) := [rp.role | some rp in entity.relatedParty]`.
      Do not reuse `related_party_role`: it calls `related_party(entity)`, which does an `http.send` on
      `entity.host`/`entity.path`, so it never works on an entity. Leave it and its HTTP mapping unchanged here.
    - make `valid_for_start_date_time` / `valid_for_end_date_time` read the TMF field `startDateTime`/`endDateTime`,
      else the current `startDataTime`/`endDataTime` (`else` chain, so HTTP behaviour is kept).
  - `mapping.json` `jsonRegoMethod`s, one parameter like their `regoMethod`:
    - `leftOperand.dome-op.relatedParty_role` → `dome_lo.related_party_roles(generic.resource_entity)`. It returns
      a list, so policies use `odrl:hasPart` (`rightOperand in leftOperand`; `isAnyOf` does not work on a list left
      operand); say so in the `description`;
    - `leftOperand.dome-op.validFor_startDateTime` → `dome_lo.valid_for_start_date_time(generic.resource_entity)`;
    - `leftOperand.dome-op.validFor_endDateTime` → `dome_lo.valid_for_end_date_time(generic.resource_entity)`.
  - `dome-op:relatedParty` and `dome-op:owner` stay HTTP-only, because they fetch the entity from the request path.
    Note this in their `description`s.
- Rego tests in `rego/tmf/`, `rego/odrl/action_test.rego` and `rego/dome/action_test.rego` for the new and changed
  functions, parameterized over action strings (match, non-match, missing `action`). In
  `rego/dome/leftOperand_test.rego`: `related_party_roles` with several parties and with none, and `validFor_*` with
  the `DateTime` field, the legacy `DataTime` field, and neither.
- Mapper unit test (parameterized): in JSON mode each action key and each dome entity operand above emits its
  `jsonRegoMethod`; in HTTP mode the output is unchanged.
- `JsonValidationApiTest`: `tmf:resource eq "product-offering"` and `tmf:lifecycleStatus eq "Launched"` against a
  TMF payload; `odrl:read` allowed for `"action": "read"` and denied for `"write"`; `odrl:use` allowed for `"read"`;
  `dome-op:relatedParty_role` `odrl:hasPart` `"Owner"` and `dome-op:validFor_endDateTime` `odrl:gt` a past timestamp (in ns, the unit `valid_for_*` returns) against
  a TMF entity.
- Run the frontend checks again, because `mapping.json` changed.

### Step 9: End-to-end TMForum scenario and documentation
- `JsonValidationApiTest`: the motivating policy, with fixtures in `examples/tmf-json/`. Two permissions, no target,
  using the standard ODRL action IRIs. The action IRIs are portable to the gateway, but the policy as written is not:
  HTTP mode still requires a target (Step 6), so do not assert gateway evaluation of this target-less policy.
  - `odrl:read`: credential country in `DE`/`AT`/`CH`;
  - `odrl:use`: same constraint plus `odrl:assignee` limited to one DID.

  Assert across payload action `read`/`use` × DE/FR × named/anonymous, the two actions the TMForum API sends:
  - `read`: DE allowed for named and anonymous; FR denied for both;
  - `use`: DE+named allowed; DE+anonymous, FR+named and FR+anonymous denied (`odrl:read` does not match `use`, so
    only the `odrl:use` permission can allow it).

  Add one negative-action row, payload action `write` with DE+named and DE+anonymous: named is allowed and anonymous
  denied, because `odrl:use` matches any action (`json_action.is_use`). Add one variant of the policy using the
  `json:read`/`json:use` actions and assert it gives the same results for all `read` and `use` rows.
- Docs:
  - `doc/REGO.md`: JSON evaluation context, the `generic.*` accessors (including `decoded_token_payload`), the
    `jsonRegoMethod` override, and permissions being or-ed. For logical operands, add a JSON-mode sentence to
    `main`'s existing "Missing values in logical constraints" section instead of writing a second one. Add a
    `jsonInput` note to the `http:jwtValue` row;
  - `README.md` section on `/validate` with a `jsonInput` example in the TMF shape from the ticket, next to `main`'s
    "Reading claims from the JWT (http:jwtValue)" section, with one sentence on where the claims come from in JSON mode;
  - `AGENTS.md`: update Key Conventions with `jsonRegoMethod` (equal-arity invariant, one shared `parameterPattern`),
    rule groups, and default deny. Carry over `main`'s two conventions from its `CLAUDE.md`: the `parameterPattern`
    record component, and that every policy value reaches the rego only through `RegoString.quote`. Change the
    `RegoMethod.java` line in Project Structure to
    `record(regoPackage, regoMethod, description, parameterPattern, jsonRegoMethod)`.
    Also fix two errors in it: the `exception/` line must read `ErrorResponse(error,status,message,timestamp)`, and
    the frontend command in Build & Test must read
    `cd frontend && npm ci && npm run lint && npm run test:ci && npm run build && npm run build:component`
    (`build:component`'s `prebuild` hook regenerates the default mappings from `mapping.json`; CI runs both).
- Acceptance: run the full `./mvnw test`, `opa test src/main/resources/rego`, and the frontend `npm run lint &&
  npm run test:ci && npm run build:component`. All must be green.
