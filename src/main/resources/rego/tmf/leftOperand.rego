package tmf.leftOperand

import rego.v1

## tmf:lifecycleStatus
# return the lifecycle status of a given entity, read from lifecycleStatus (TMF v4/v5), else from lifeCycleStatus
life_cycle_status(entity) := status if {
	status := entity.lifecycleStatus
} else := entity.lifeCycleStatus

## tmf:resource
# retrieves the type of the resource from the path
resource_type(http_part) := resource if {
	path_without_query := split(http_part.path, "?")[0]
	path_elements := split(path_without_query, "/")

	# reverse the path to get the potential id element first
	reversed := array.reverse(path_elements)

	# remove the (potential) id element from the path array
	non_id_parts := [path_element | some path_element in reversed; not contains(path_element, "ngsi-ld")]

	# after removal of the id, the resource is the first one to be retrieved
	resource = non_id_parts[0]
}

## tmf:resource
# retrieves the type of the resource from a jsonInput payload
resource_type_from_payload(payload) := payload.resource.type
