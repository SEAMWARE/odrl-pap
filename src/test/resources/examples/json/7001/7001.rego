package system

import rego.v1
import data.utils.helper as helper
import data.utils.generic as generic
import data.json.action as json_action
import data.vc.assignee as vc_assignee
import data.odrl.target as odrl_target

default is_allowed := false

is_allowed if {
json_action.is_read(generic.payload)
vc_assignee.is_any
odrl_target.is_target(helper.target,"urn:example:resource:1")
}
