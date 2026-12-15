# REGO Methods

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
| `generic.decoded_token_payload` | `subject.claims` if it is an object, else the payload of the decoded `subject.token` (a `Bearer ` prefix is removed). The token is not verified. |
| `generic.verifiable_credential` | `verifiableCredential`, else `vc`, of the decoded token payload; of an array, the first credential |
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

In both contexts every permission becomes one `is_allowed` rule, so the permissions of a policy are alternatives.
`default is_allowed := false` denies a request that no permission allows.

## dome

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| action | dome-op:create | default | Check if the given request is a creation |
| leftOperand | dome-op:role | role(verifiable_credential, | retrieves the roles from the (lear) credential, that target the current organization |
| leftOperand | dome-op:currentParty | current_party(credential) | the current (organization)party, |
| leftOperand | dome-op:relatedParty | related_party(http_part) | get the entity from tm-forum and extract related party |
| leftOperand | dome-op:owner | owner(related_party) | filter the given list of related_party(ies) for one with role "Owner" |
| leftOperand | dome-op:relatedParty_role | related_party_role(entity) | return the role from the related party of an entity |
| leftOperand | dome-op:validFor_endDateTime | valid_for_end_date_time(entity) | return the end of the validity of an entity |
| leftOperand | dome-op:validFor_startDateTime | valid_for_start_date_time(entity) | return the start of the validity of an entity |

## odrl

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| rightOperand | odrl:policyUsage | policy_usage | return the current time in ms, e.g. the time that the policy is used |
| operand | odrl:and | default | checks if all given constraints are true |
| operand | odrl:andSequence | default | checks if all given constraints are true |
| operand | odrl:or | default | check that at least one of the constraints is true |
| operand | odrl:xone | default | check that exactly one of the constraints is true |
| operator | odrl:eq | default | check that both operands are equal |
| operator | odrl:hasPart | default | check that the rightOperand is in the leftOperand |
| operator | odrl:gt | default | check that the leftOperand is greater than the rightOperand |
| operator | odrl:gteq | default | check that the leftOperand is greater or equal to the rightOperand |
| operator | odrl:isAllOf | default | check that the given sets are equal |
| operator | odrl:isAnyOf | default | check that the leftOperand is contained in the rightOperand set |
| operator | odrl:isNoneOf | default | check that the leftOperand is not contained in the rightOperand set |
| operator | odrl:isPartOf | default | check that the rightOperand is contained in the leftOperand set |
| operator | odrl:lt | default | check that the leftOperand is less than the rightOperand |
| operator | odrl:lteq | default | check that the leftOperand is less or equal to the rightOperand |
| operator | odrl:neq | default | check that the operands are unequal |
| operator | odrl:regex | regex_operator(leftOperand, | default regex_operator(leftOperand, rightOperand) := false |
| action | odrl:modify | default | checks if the given request is a modification |
| action | odrl:delete | default | checks if the given request is a deletion |
| action | odrl:read | default | checks if the given request is a read operation |
| action | odrl:use | default | checks if the given request is a usage |
| target | odrl:target,odrl:uid | default | check that the uid of the target is equal to the given uid |
| assignee | odrl:uid,odrl:assignee | default | is the given user id the same as the given uid |

## ordl

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| leftOperand | odrl:currentTime | current_time | returns the current time in ms |
| leftOperand | odrl:dayOfWeek | day_of_week(ts) | Day of week from timestamp (0=Mon, 6=Sun) |
| leftOperand | odrl:hourOfDay | hour_of_day(ts) | Hour of day (UTC) from timestamp (0–23) |

## gaiax

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| constraint | ovc:constraints | default | evaluates all provided constraints |
| constraint | ovc:credentialSubjectType | default | compares the credentials' subject-type with the provided one |
| leftOperand | ovc:leftOperand | getClaim(verifiable_credential, | retrieves the claim from the credential, using the json-path of the claim |

## json

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| action | json:read | default | checks if the action field in the JSON payload indicates a read operation |
| action | json:write | default | checks if the action field in the JSON payload indicates a write operation |
| action | json:create | default | checks if the action field in the JSON payload indicates a create operation |
| action | json:delete | default | checks if the action field in the JSON payload indicates a delete operation |
| action | json:use | default | checks if the action field in the JSON payload indicates any usage operation |
| leftOperand | json:payloadValue | # | extracts a value from the JSON payload at a given dot-notation path (e.g., "$.my.field") |
| leftOperand | json:subjectValue | subject_value(subject, | extracts a value from the subject/identity object at a given dot-notation path |
| leftOperand | json:payloadType | payload_type(payload) | returns the type field from the JSON payload |

## utils

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| helper | ## | organization_did | did of the organization running the PAP |
| helper | ## | request | the request as part of the policy input |
| helper | ## | body | the request body as json object |
| helper | ## | http_part | the http request |
| helper | ## | headers | the headers of the request |
| helper | ## | authorization | the (undecoded) authorization header |
| helper | ## | decoded_authorization | the decoded authorization jwt |
| helper | ## | decoded_token_payload | the decoded payload of the jwt |
| helper | ## | verifiable_credential | the verifiable credential received as part of the token |
| helper | ## | issuer | the issuer of the credential |
| helper | ## | token | the unprefixed bearer token |
| helper | ## | entity | the entity provided as http-body |
| helper | ## | target | the target of the request, found as the last part of the path |
| generic | organization_did | organization_did | did of the organization running the PAP |
| generic | request | request | the full input request object |
| generic | payload | payload | the JSON payload from the input request |
| generic | entity | entity | alias for the payload, for compatibility with existing mappings that use helper.entity |
| generic | subject | subject | the subject/identity information from the input request |
| generic | identity | identity | the identity of the requesting party, e.g. its did |
| generic | resource_entity | resource_entity | the entity of the payload's resource, e.g. a TMForum entity |
| generic | target | target | the payload's target field, else the id of the payload's resource (e.g. a TMForum entity) |
| generic | decoded_token_payload | decoded_token_payload | the jwt claims of the subject: subject.claims if the caller already decoded them, else the decoded subject.token. |
| generic | verifiable_credential | verifiable_credential | the verifiable credential of the subject's claims, read from verifiableCredential, else from vc. |
| generic | get_value | # | extracts a value from the payload at a given dot-notation path (e.g., "$.my.field") |
| generic | get_subject_value | get_subject_value(value_path) | extracts a value from the subject at a given dot-notation path |

## ngsild

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| action | ngsild:create | default | Check if the given request is a creation |
| leftOperand | ngsi-ld:entityType | entity_type(http_part) | retrieves the type from an entity, either from the request path or from the body - for a batch, the type all of its entities have |
| leftOperand | ngsi-ld:<property> | # | retrieves the value of the property, only applies to properties of type "Property". |
| leftOperand | ngsi-ld:<property>_observedAt | # | retrieves the observedAt of the property The method should be concretized in the mapping.json, |
| leftOperand | ngsi-ld:<property>_modifiedAt | # | retrieves the modifiedAt of the property The method should be concretized in the mapping.json, |
| leftOperand | ngsi-ld:<relationship> | # | retrieves the object of the relationship, only applies to properties of type "Relationship". |
| leftOperand | ngsi-ld:entityTypeGroup | entity_type_group(http_part) | returns the entity type - let the operator do the comparison |

## tmf

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| action | tmf:create | default | Check if the given request is a creation |
| leftOperand | tmf:lifecycleStatus | life_cycle_status(entity) | return the lifeCycleStatus of a given entity |
| leftOperand | tmf:resource | resource_type(http_part) | retrieves the type of the resource from the path |

## dspace

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| action | dspace:read | default | allows if the request scope is not a contract negotiation or transfer process |
| action | dspace:use | is_use(_) | allows any request scope unconditionally |
| leftOperand | dspace:membershipType | membership_type(subject) | retrieves the membershipType from a MembershipCredential in the vc claims |
| leftOperand | dspace:scope | scope(request) | retrieves the scope from the payload |
| leftOperand | dspace:participant | participant(request) | retrieves the participant from the payload |

## vc

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| assignee | odrl:any | is_any | allows for any user |
| leftOperand | vc:role | role(verifiable_credential, | retrieves the roles from the credential, that target the current organization |
| leftOperand | vc:currentParty | current_party(credential) | the current (organization)party, |
| leftOperand | vc:type | types(verifiable_credential) | the type(s) of the current credential. Converted to array if string type. |

## http

| ODRL Class | ODRL Key | Rego-Method | Description |
| --- | --- | --- | --- |
| operator | http:isInPath | default | check that left operand is in the path of the right operand |
| leftOperand | http:path | path(http_part) | returns the currently requested path |
| leftOperand | http:bodyValue | body_value(body, | retrieves the value of the body content at the given path. |
| leftOperand | http:jwtValue | jwt_value(token_payload, | retrieves the value of the claim at the given path from the decoded jwt of the request. With `jsonInput`, the claims are `generic.decoded_token_payload`. |
