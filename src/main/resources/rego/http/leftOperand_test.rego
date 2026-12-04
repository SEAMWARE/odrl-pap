package http.leftOperand_test

import data.http.leftOperand
import data.odrl.operand
import data.odrl.operator

# -----------------------
# Tests for http:path
# -----------------------
test_path_returns_path if {
	http_part := {"path": "/api/v1/users"}
	leftOperand.path(http_part) == "/api/v1/users"
}

# -----------------------
# Tests for http:body_value
# -----------------------
test_body_value_simple if {
	body := {"my": {"fancy": {"property": 42}}}
	value_path := "$.my.fancy.property"
	leftOperand.body_value(body, value_path) == 42
}

test_body_value_nested_string if {
	body := {"user": {"profile": {"name": "Alice"}}}
	value_path := "$.user.profile.name"
	leftOperand.body_value(body, value_path) == "Alice"
}

test_body_value_missing_property if {
	body := {"user": {"profile": {"age": 30}}}
	value_path := "$.user.profile.name"
	not leftOperand.body_value(body, value_path)
}

test_body_value_empty_body if {
	body := {}
	value_path := "$.anything"
	not leftOperand.body_value(body, value_path)
}

test_body_value_root_property if {
	body := {"root": "value"}
	value_path := "$.root"
	leftOperand.body_value(body, value_path) == "value"
}

# -----------------------
# Tests for http:jwt_value
# -----------------------
test_jwt_value_top_level_claim if {
	token_payload := {"sub": "user-1", "iss": "https://idp.example.org"}
	leftOperand.jwt_value(token_payload, "$.sub") == "user-1"
}

test_jwt_value_nested_array_claim if {
	token_payload := {"realm_access": {"roles": ["reader", "writer"]}}
	leftOperand.jwt_value(token_payload, "$.realm_access.roles") == ["reader", "writer"]
}

test_jwt_value_nested_object_claim if {
	token_payload := {"resource_access": {"my-client": {"roles": ["admin"]}}}
	leftOperand.jwt_value(token_payload, "$.resource_access.my-client") == {"roles": ["admin"]}
}

test_jwt_value_missing_claim if {
	token_payload := {"realm_access": {"roles": ["reader"]}}
	not leftOperand.jwt_value(token_payload, "$.realm_access.groups")
}

test_jwt_value_empty_payload if {
	token_payload := {}
	not leftOperand.jwt_value(token_payload, "$.sub")
}

# -----------------------
# Tests for http:jwt_value in logical constraints
# -----------------------
test_jwt_value_or_missing_claim_and_true_member if {
	token_payload := {"sub": "alice"}
	operand.or_operand([
		true in [member_result | member_result := operator.eq_operator(leftOperand.jwt_value(token_payload, "$.missing"), "x")],
		true in [member_result | member_result := true],
	])
}

test_jwt_value_or_missing_claim_and_false_member if {
	token_payload := {"sub": "alice"}
	not operand.or_operand([
		true in [member_result | member_result := operator.eq_operator(leftOperand.jwt_value(token_payload, "$.missing"), "x")],
		true in [member_result | member_result := false],
	])
}

test_jwt_value_and_neq_on_missing_claim if {
	token_payload := {"sub": "alice"}
	not operand.and_operand([
		true in [member_result | member_result := operator.n_eq_operator(leftOperand.jwt_value(token_payload, "$.missing"), "x")],
		true in [member_result | member_result := true],
	])
}

test_jwt_value_xone_missing_claim_and_true_member if {
	token_payload := {"sub": "alice"}
	operand.only_one_operand([
		true in [member_result | member_result := operator.eq_operator(leftOperand.jwt_value(token_payload, "$.missing"), "x")],
		true in [member_result | member_result := true],
	])
}

test_jwt_value_or_without_token if {
	operand.or_operand([
		true in [member_result | member_result := operator.eq_operator(leftOperand.jwt_value(data.no_token, "$.sub"), "alice")],
		true in [member_result | member_result := true],
	])
}

test_jwt_value_and_present_claim if {
	token_payload := {"sub": "alice"}
	operand.and_operand([
		true in [member_result | member_result := operator.eq_operator(leftOperand.jwt_value(token_payload, "$.sub"), "alice")],
		true in [member_result | member_result := true],
	])
}
