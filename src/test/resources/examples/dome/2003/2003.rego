package system

import rego.v1
import data.utils.helper as helper
import data.utils.generic as generic
import data.dome.action as dome_action
import data.dome.leftOperand as dome_lo
import data.odrl.operator as odrl_operator
import data.odrl.operand as odrl_operand

default is_allowed := false

is_allowed if {
dome_action.is_creation(helper.http_part)
odrl_operator.has_part_operator(dome_lo.role(helper.verifiable_credential, helper.organization_did),"seller")
odrl_operand.and_sequence_operand([true in [member_result | member_result := odrl_operator.eq_operator(dome_lo.related_party(helper.http_part),dome_lo.current_party(helper.verifiable_credential))],true in [member_result | member_result := odrl_operator.eq_operator(dome_lo.related_party_role(helper.entity),"Owner")]])
}
