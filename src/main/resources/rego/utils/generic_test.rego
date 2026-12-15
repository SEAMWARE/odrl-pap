package utils.generic_test

import data.odrl.operand
import data.odrl.operator
import data.utils.generic
import rego.v1

credential := {"type": ["VerifiableCredential", "UserCredential"], "credentialSubject": {"country": "DE"}}

signing_key := {"kty": "oct", "k": "c2VjcmV0"}

token_for(claims) := io.jwt.encode_sign({"alg": "HS256", "typ": "JWT"}, claims, signing_key)

request_with_subject(subject) := {"request": {"payload": {}, "subject": subject}}

# -----------------------
# Tests for decoded_token_payload
# -----------------------
test_decoded_token_payload_from_claims if {
	claims := {"sub": "alice"}
	generic.decoded_token_payload == claims with input as request_with_subject({"claims": claims})
}

test_decoded_token_payload_claims_preferred_over_token if {
	subject := {"claims": {"sub": "alice"}, "token": token_for({"sub": "bob"})}
	generic.decoded_token_payload == {"sub": "alice"} with input as request_with_subject(subject)
}

test_decoded_token_payload_from_bearer_token if {
	subject := {"token": concat(" ", ["Bearer", token_for({"sub": "alice"})])}
	generic.decoded_token_payload == {"sub": "alice"} with input as request_with_subject(subject)
}

test_decoded_token_payload_from_lowercase_bearer_token if {
	subject := {"token": concat(" ", ["bearer", token_for({"sub": "alice"})])}
	generic.decoded_token_payload == {"sub": "alice"} with input as request_with_subject(subject)
}

test_decoded_token_payload_from_unprefixed_token if {
	subject := {"token": token_for({"sub": "alice"})}
	generic.decoded_token_payload == {"sub": "alice"} with input as request_with_subject(subject)
}

test_decoded_token_payload_absent if {
	not generic.decoded_token_payload with input as request_with_subject({"id": "alice"})
}

# -----------------------
# Tests for verifiable_credential
# -----------------------
test_verifiable_credential_from_verifiable_credential_object if {
	subject := {"claims": {"verifiableCredential": credential}}
	generic.verifiable_credential == credential with input as request_with_subject(subject)
}

test_verifiable_credential_from_verifiable_credential_array if {
	subject := {"claims": {"verifiableCredential": [credential, {"type": ["Other"]}]}}
	generic.verifiable_credential == credential with input as request_with_subject(subject)
}

test_verifiable_credential_from_vc_object if {
	subject := {"claims": {"vc": credential}}
	generic.verifiable_credential == credential with input as request_with_subject(subject)
}

test_verifiable_credential_from_vc_array if {
	subject := {"claims": {"vc": [credential]}}
	generic.verifiable_credential == credential with input as request_with_subject(subject)
}

test_verifiable_credential_prefers_verifiable_credential_over_vc if {
	subject := {"claims": {"verifiableCredential": credential, "vc": {"type": ["Other"]}}}
	generic.verifiable_credential == credential with input as request_with_subject(subject)
}

test_verifiable_credential_from_token if {
	subject := {"token": token_for({"verifiableCredential": credential})}
	generic.verifiable_credential == credential with input as request_with_subject(subject)
}

test_verifiable_credential_absent if {
	not generic.verifiable_credential with input as request_with_subject({"claims": {"sub": "alice"}})
}

test_verifiable_credential_empty_array if {
	not generic.verifiable_credential with input as request_with_subject({"claims": {"vc": []}})
}

# -----------------------
# Tests for get_value / get_subject_value
# -----------------------
test_get_value_plain_path if {
	generic.get_value("$.my.field") == 1 with input as {"request": {"payload": {"my": {"field": 1}}}}
}

test_get_value_array_index if {
	payload := {"relatedParty": [{"role": "Owner"}]}
	generic.get_value("$.relatedParty.0.role") == "Owner" with input as {"request": {"payload": payload}}
}

test_get_value_numeric_string_key if {
	generic.get_value("$.codes.0") == "zero" with input as {"request": {"payload": {"codes": {"0": "zero"}}}}
}

test_get_value_missing_path if {
	not generic.get_value("$.my.other") with input as {"request": {"payload": {"my": {"field": 1}}}}
}

test_get_subject_value_array_index if {
	subject := {"claims": {"vc": [{"credentialSubject": {"country": "DE"}}]}}
	generic.get_subject_value("$.claims.vc.0.credentialSubject.country") == "DE" with input as request_with_subject(subject)
}

test_get_subject_value_missing_path if {
	not generic.get_subject_value("$.claims.sub") with input as request_with_subject({"claims": {}})
}

# -----------------------
# Tests for identity / target
# -----------------------
test_identity if {
	generic.identity == "did:web:a.example.org" with input as request_with_subject({"identity": "did:web:a.example.org"})
}

test_identity_absent if {
	not generic.identity with input as request_with_subject({"claims": {}})
}

request_with_payload(payload) := {"request": {"payload": payload}}

test_target_from_target if {
	generic.target == "urn:a" with input as request_with_payload({"target": "urn:a"})
}

test_target_from_resource_id if {
	generic.target == "urn:b" with input as request_with_payload({"resource": {"id": "urn:b"}})
}

test_target_prefers_target_over_resource_id if {
	generic.target == "urn:a" with input as request_with_payload({"target": "urn:a", "resource": {"id": "urn:b"}})
}

test_target_absent if {
	not generic.target with input as request_with_payload({"resource": {"lifecycleStatus": "Launched"}})
}

# -----------------------
# Tests for subject accessors in logical constraints of an anonymous request
# -----------------------
anonymous_request := {"request": {"payload": {"action": "read"}}}

test_or_identity_of_anonymous_request_counts_as_false if {
	operand.or_operand([
		true in [member_result | member_result := operator.eq_operator(generic.get_value("$.action"), "read")],
		true in [member_result | member_result := operator.is_any_of_operator(generic.identity, ["did:web:a.example.org"])],
	]) with input as anonymous_request
}

test_or_credential_and_token_of_anonymous_request_count_as_false if {
	operand.or_operand([
		true in [member_result | member_result := operator.eq_operator(generic.verifiable_credential.credentialSubject.country, "DE")],
		true in [member_result | member_result := operator.eq_operator(generic.decoded_token_payload.sub, "alice")],
		true in [member_result | member_result := true],
	]) with input as anonymous_request
}
