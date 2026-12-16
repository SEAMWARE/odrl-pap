package system

import rego.v1
import data.utils.helper as helper
import data.utils.generic as generic
import data.odrl.action as odrl_action
import data.dome.leftOperand as dome_lo
import data.odrl.operator as odrl_operator
import data.odrl.target as odrl_target

default is_allowed := false

is_allowed if {
odrl_action.is_read(helper.http_part)
odrl_operator.has_part_operator(dome_lo.role(helper.verifiable_credential, helper.organization_did),"onboarder")
odrl_target.is_target(helper.target,"urn:ngsi-ld:button:onboard")
}
