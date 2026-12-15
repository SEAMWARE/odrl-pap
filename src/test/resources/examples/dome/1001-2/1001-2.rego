package system

import rego.v1
import data.utils.helper as helper
import data.utils.generic as generic
import data.odrl.action as odrl_action
import data.odrl.assignee as odrl_assignee
import data.odrl.target as odrl_target
import data.odrl.leftOperand as odrl_lo
import data.odrl.operator as odrl_operator
import data.odrl.operand as odrl_operand

default is_allowed := false

is_allowed if {
odrl_action.is_use(helper.http_part)
odrl_assignee.is_user(helper.issuer,"urn:ngsi-ld:organization:0b03975e-7ded-4fbd-9c3b-a5d6550df7e2")
odrl_target.is_target(helper.target,"urn:ngsi-ld:product-offering:62d4f929-d29d-4070-ae1f-9fe7dd1de5f6")
odrl_operand.or_operand([true in [member_result | member_result := odrl_operand.and_operand([true in [member_result | member_result := odrl_operator.gt_operator(odrl_lo.current_time,1703980800000)],true in [member_result | member_result := odrl_operator.lt_operator(odrl_lo.current_time,1735689600000)]])],true in [member_result | member_result := odrl_operand.and_operand([true in [member_result | member_result := odrl_operator.gt_operator(odrl_lo.current_time,1767139200000)],true in [member_result | member_result := odrl_operator.lt_operator(odrl_lo.current_time,1798761600000)]])]])
}
