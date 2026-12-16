package json.leftOperand_test

import data.json.leftOperand
import rego.v1

# -----------------------
# Tests for json:payloadValue
# -----------------------
test_payload_value_plain_path if {
	payload := {"my": {"fancy": {"property": 42}}}
	leftOperand.payload_value(payload, "$.my.fancy.property") == 42
}

test_payload_value_array_index if {
	payload := {"relatedParty": [{"role": "Owner"}, {"role": "Seller"}]}
	leftOperand.payload_value(payload, "$.relatedParty.1.role") == "Seller"
}

test_payload_value_numeric_string_key if {
	payload := {"codes": {"0": "zero"}}
	leftOperand.payload_value(payload, "$.codes.0") == "zero"
}

test_payload_value_missing_path if {
	payload := {"my": {"field": 1}}
	not leftOperand.payload_value(payload, "$.my.other")
}

# -----------------------
# Tests for json:subjectValue
# -----------------------
test_subject_value_plain_path if {
	subject := {"claims": {"sub": "alice"}}
	leftOperand.subject_value(subject, "$.claims.sub") == "alice"
}

test_subject_value_array_index if {
	subject := {"claims": {"vc": [{"credentialSubject": {"country": "DE"}}]}}
	leftOperand.subject_value(subject, "$.claims.vc.0.credentialSubject.country") == "DE"
}

test_subject_value_numeric_string_key if {
	subject := {"codes": {"0": "zero"}}
	leftOperand.subject_value(subject, "$.codes.0") == "zero"
}

test_subject_value_missing_path if {
	subject := {"claims": {"sub": "alice"}}
	not leftOperand.subject_value(subject, "$.claims.vc.0")
}
