# Policy evaluation

How the PAP translates and evaluates policies. The rego methods behind each ODRL key are listed in
[REGO.md](REGO.md).

## Parameterized operands

Some operands need an additional parameter from the policy - for example `http:bodyValue`, which needs
the path of the body-element to read, `http:jwtValue`, which needs the JSON-path of the claim in the
bearer jwt, or `ovc:leftOperand`, which needs the JSON-path of the claim.
Such an operand has to be written as the namespaced key itself, carrying the parameter as its value:

```json
{
  "@type": "odrl:Constraint",
  "http:bodyValue": "$.numNodes.value",
  "odrl:operator": { "@id": "odrl:eq" },
  "odrl:rightOperand": "3"
}
```

Referencing it via `"odrl:leftOperand": {"@id": "http:bodyValue"}` provides no parameter and is
rejected with a `400`, since the generated rego would be incomplete. The `/mappings` endpoint reports
the number of required parameters per mapping as `parameterCount`.

### Accepted parameters

A mapping can narrow the parameters it accepts with `parameterPattern` in `mapping.json`. The path-based
operands - `http:bodyValue`, `http:jwtValue`, `ovc:leftOperand`, `json:payloadValue` and `json:subjectValue` -
declare `^\$(\.[^.\[\]"\\\s]+)+$`, so a parameter has to be a dot-notation path with at least one
segment, e.g. `$.realm_access.roles` or `$.credentialSubject.gx:legalAddress`. A parameter that does not
match is rejected with a `400` naming the operand. This covers the paths that could never match anyway
(`$`, `$.a.`, `$..a`, bracket notation such as `$.roles[0]`) and the characters that would otherwise end
the rego string literal the parameter is rendered into.

Every value a policy contributes to the generated rego - a parameter, a right operand, a target- or an
assignee-id - is rendered as an escaped rego string literal, so a quote or a backslash in it cannot close
the literal and have the rest of the value compiled as rego.

## Missing values in logical constraints

If a member of `odrl:and`, `odrl:andSequence` or `odrl:or` cannot be evaluated, for example because a body
value, a JWT claim or a credential claim does not exist, that member counts as `false`. The other members are
evaluated as usual, so `odrl:or` with one missing value and one true member permits.

`odrl:xone` is the exception: if any value inside it is missing, also in a nested logical constraint, the whole
`odrl:xone` is `false`. Otherwise a caller could turn a denial into a permission by leaving out a token or a body
value that makes another member true.

A top-level constraint with a missing value is always `false`, also for `odrl:neq` and `odrl:isNoneOf`.

The rego is generated when a policy is saved. Policies saved before this behaviour was introduced keep the old
behaviour, where a missing value made the whole logical constraint `false`, until they are saved again.

The same holds in the JSON evaluation context (`/validate` with `jsonInput`): a payload value, a subject value or a
claim that the `jsonInput` does not contain is a missing value.

## JSON evaluation context

`POST /validate` with a `jsonInput` translates the policy for the JSON evaluation context, otherwise for the HTTP
context. The input reaches OPA as `input.request.payload` and `input.request.subject`, and is read through the
`generic` helpers of `utils/generic.rego` instead of the PEP-specific `helper`:

| Helper | Value |
| --- | --- |
| `generic.payload` | `jsonInput.payload` |
| `generic.subject` | `jsonInput.subject` |
| `generic.identity` | `subject.identity`, compared by `odrl:assignee` |
| `generic.target` | `payload.target`, else `payload.resource.id`, compared by `odrl:target` |
| `generic.resource_entity` | `payload.resource.entity`, the TMF entity read by `tmf:lifecycleStatus` and the `dome-op:` entity operands |
| `generic.decoded_token_payload` | `subject.claims` if it is an object. The claims are trusted as given, so the caller has to take them from a token it verified; `subject.token` is not read. |
| `generic.verifiable_credential` | `verifiableCredential`, else `vc`, of `subject.claims`; of an array, only the first credential |
| `generic.get_value(path)`, `generic.get_subject_value(path)` | value at a `$.a.b` path of the payload or the subject |

A `mapping.json` entry selects its JSON-context rule with the optional `jsonRegoMethod`. Without it, `regoMethod` is
used in both contexts. Both templates take the same number of `%s` parameters and share one `parameterPattern`, so a
policy that maps in one context also maps in the other:

```json
"read": {
  "regoPackage": "odrl.action as odrl_action",
  "regoMethod": "odrl_action.is_read(helper.http_part)",
  "jsonRegoMethod": "odrl_action.is_read_from_payload(generic.payload)"
}
```

Every entry without a `jsonRegoMethod` that reads `helper` finds no HTTP request in the JSON context and evaluates to
`false`. These are `ngsild:create`, `http:path`, `http:bodyValue`, `ngsi-ld:entityType`, `ngsi-ld:entityTypeGroup`,
`dome-op:relatedParty` and `dome-op:owner`. In the JSON context, `odrl:target` and `odrl:assignee`
are optional; in the HTTP context a permission without them is rejected with a `400`.

## Several permissions are alternatives

In both contexts every permission becomes one `is_allowed` rule, so the permissions of a policy, and the policies of
an `@graph`, are alternatives. A request is allowed if any one permission allows it, and denied if none does
(`default is_allowed := false`).

Earlier versions required *all* permissions of a policy to hold. The rego is generated when a policy is saved, so
policies saved before this version keep the old behaviour until they are saved again. Saving a policy with more than
one permission therefore widens it. On startup, the PAP logs a warning listing the ids of the stored policies translated
by an earlier version. Review such policies before re-saving them, or merge their constraints into a single permission
if all of them must hold.
