package system

import rego.v1
import data.utils.helper as helper
import data.utils.generic as generic
import data.odrl.action as odrl_action
import data.dome.leftOperand as dome_lo
import data.odrl.operator as odrl_operator

default is_allowed := false

is_allowed if {
odrl_action.is_modification(helper.http_part)
odrl_operator.has_part_operator(dome_lo.role(helper.verifiable_credential, helper.organization_did),"seller")
odrl_operator.eq_operator(dome_lo.related_party(helper.http_part),dome_lo.current_party(helper.verifiable_credential))
}
