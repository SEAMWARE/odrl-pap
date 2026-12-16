package odrl.action

import rego.v1

import data.json.action as json_action

## odrl:modify
# checks if the given request is a modification
default is_modification(request) := false

is_modification(request) if request.method == "PATCH"

## odrl:delete
# checks if the given request is a deletion
default is_deletion(request) := false

is_deletion(request) if request.method == "DELETE"

## odrl:read
# checks if the given request is a read operation
default is_read(request) := false

is_read(request) if request.method == "GET"

## odrl:use
# checks if the given request is a usage
default is_use(request) := false

is_use(request) if request.method in ["DELETE", "GET", "POST", "PUT", "PATCH"]

## odrl:modify
# checks if the action of the given jsonInput payload is a modification; "write" counts too, as dome-op:write does over http
default is_modification_from_payload(payload) := false

is_modification_from_payload(payload) if payload.action in {"modify", "write"}

## odrl:delete
# checks if the action of the given jsonInput payload is a deletion
default is_deletion_from_payload(payload) := false

is_deletion_from_payload(payload) if json_action.is_delete(payload)

## odrl:read
# checks if the action of the given jsonInput payload is a read operation
default is_read_from_payload(payload) := false

is_read_from_payload(payload) if json_action.is_read(payload)

## odrl:use
# checks if the action of the given jsonInput payload is any usage
default is_use_from_payload(payload) := false

is_use_from_payload(payload) if json_action.is_use(payload)
