package dome.action_test

import data.dome.action

# Should return true if the request method is POST
test_is_creation_true if {
	action.is_creation({"method": "POST"})
}

# Should return false if the request method is not POST
test_is_creation_false if {
	action.is_creation({"method": "GET"}) == false
}

# is_creation_from_payload is true only for the "create" action of a jsonInput payload
creation_from_payload_cases := {
	"create": {"payload": {"action": "create"}, "expected": true},
	"read": {"payload": {"action": "read"}, "expected": false},
	"missing action": {"payload": {}, "expected": false},
}

test_is_creation_from_payload[name] if {
	some name, tc in creation_from_payload_cases
	action.is_creation_from_payload(tc.payload) == tc.expected
}
