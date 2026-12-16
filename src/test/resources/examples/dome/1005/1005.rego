package system

import rego.v1
import data.utils.helper as helper
import data.utils.generic as generic
import data.odrl.action as odrl_action
import data.odrl.assignee as odrl_assignee
import data.dome.leftOperand as dome_lo
import data.odrl.operator as odrl_operator

default is_allowed := false

is_allowed if {
odrl_action.is_modification(helper.http_part)
odrl_assignee.is_user(helper.issuer,"urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")
odrl_operator.eq_operator(dome_lo.owner(dome_lo.related_party(helper.http_part)),dome_lo.current_party(helper.verifiable_credential))
}
