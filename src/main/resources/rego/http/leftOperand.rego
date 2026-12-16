package http.leftOperand

import rego.v1

## http:path
# returns the currently requested path
path(http_part) := path if {
    path := http_part.headers["x-stripped-path"]
} else := http_part.path

## http:bodyValue
# retrieves the value of the body content at the given path.
body_value(body, value_path) := _value_at_path(body, value_path)

## http:jwtValue
# retrieves the value of the claim at the given path from the decoded jwt of the request. With jsonInput, the claims are generic.decoded_token_payload (subject.claims).
jwt_value(token_payload, claim_path) := _value_at_path(token_payload, claim_path)

# value of the json document at the given "$.a.b" path, undefined if the path does not exist.
_value_at_path(document, value_path) := property if {
	# split the path into an array of keys - e.g. "$.my.fancy.property" becomes ["my","fancy","property"]
	key_array := split(trim_prefix(value_path, "$."), ".")

	# walk through the document, providing tuples of path array & value - e.g. [["my","fancy","property"], "value]
	walk(document, walked_tuple)

	# check that we found the property keyed by our path; array indices are numbers, hence the string comparison
	[sprintf("%v", [p]) | some p in walked_tuple[0]] == key_array

	# return the actual value
	property = walked_tuple[1]
}
