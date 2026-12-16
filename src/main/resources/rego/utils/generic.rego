package utils.generic

import rego.v1

import data.json.leftOperand as json_lo

## organization_did
# did of the organization running the PAP
organization_did := data.data.organizationDid

## request
# the full input request object
request := input.request

## payload
# the JSON payload from the input request
payload := request.payload

## entity
# alias for the payload, for compatibility with existing mappings that use helper.entity
entity := payload

## resource_entity
# the entity of the payload's resource, e.g. a TMForum entity
resource_entity := payload.resource.entity

## subject
# the subject/identity information from the input request
subject := request.subject

## identity
# the identity of the requesting party, e.g. its did
identity := subject.identity

## target
# the payload's target field, else the id of the payload's resource (e.g. a TMForum entity)
target := payload_target if {
	payload_target := payload.target
} else := payload.resource.id

## decoded_token_payload
# the jwt claims of the subject: subject.claims if the caller already decoded them, else the decoded subject.token.
# The token is only decoded: neither its signature nor exp/nbf are checked, so the caller of /validate has to verify it.
decoded_token_payload := subject.claims if {
	is_object(subject.claims)
} else := io.jwt.decode(_token)[1]

# the subject's token without its bearer prefix
_token := trim_prefix(trim_prefix(subject.token, "Bearer "), "bearer ")

## verifiable_credential
# the verifiable credential of the subject's claims, read from verifiableCredential, else from vc.
# Only the first credential of an array is evaluated.
verifiable_credential := _credentials[0] if {
	is_array(_credentials)
} else := _credentials if {
	is_object(_credentials)
}

# the credential claim, as an object or array of objects
_credentials := credentials if {
	credentials := decoded_token_payload.verifiableCredential
} else := credentials if {
	credentials := decoded_token_payload.vc
}

## get_value
# extracts a value from the payload at a given dot-notation path (e.g., "$.my.field")
get_value(value_path) := json_lo.payload_value(payload, value_path)

## get_subject_value
# extracts a value from the subject at a given dot-notation path
get_subject_value(value_path) := json_lo.subject_value(subject, value_path)
