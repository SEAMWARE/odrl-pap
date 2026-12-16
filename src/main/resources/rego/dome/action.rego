package dome.action

import rego.v1

## dome-op:create
# Check if the given request is a creation
default is_creation(request) := false

is_creation(request) if request.method == "POST"

## dome-op:create
# Check if the action of the given jsonInput payload is a creation
default is_creation_from_payload(payload) := false

is_creation_from_payload(payload) if payload.action == "create"
