package json.leftOperand

import rego.v1

## json:payloadValue
# extracts a value from the JSON payload at a given dot-notation path (e.g., "$.my.field")
payload_value(payload, value_path) := _value_at_path(payload, value_path)

## json:subjectValue
# extracts a value from the subject/identity object at a given dot-notation path
subject_value(subject, value_path) := _value_at_path(subject, value_path)

## json:payloadType
# returns the type field from the JSON payload
payload_type(payload) := payload.type

# value of the json document at the given "$.a.b" path, undefined if the path does not exist.
# Segments are compared as strings, so "$.list.0" addresses an array element and "$.map.0" a "0" key.
_value_at_path(document, value_path) := property if {
	# split the path into an array of keys - e.g. "$.my.fancy.property" becomes ["my","fancy","property"]
	key_array := split(trim_prefix(value_path, "$."), ".")

	# walk through the document, providing tuples of path array & value
	walk(document, walked_tuple)

	# check that we found the property keyed by our path; array indices are numbers, hence the string comparison
	[sprintf("%v", [p]) | some p in walked_tuple[0]] == key_array

	# return the actual value
	property = walked_tuple[1]
}
