package system

import rego.v1
import data.utils.helper as helper
import data.utils.generic as generic
import data.odrl.action as odrl_action
import data.odrl.assignee as odrl_assignee
import data.tmf.leftOperand as tmf_lo
import data.dome.leftOperand as dome_lo
import data.odrl.rightOperand as odrl_ro
import data.odrl.operator as odrl_operator
import data.odrl.operand as odrl_operand

default is_allowed := false

is_allowed if {
odrl_action.is_read(helper.http_part)
odrl_assignee.is_user(helper.issuer,"urn:assignee")
odrl_operand.and_sequence_operand([true in [member_result | member_result := odrl_operator.n_eq_operator(tmf_lo.life_cycle_status(helper.entity),"Retired")],true in [member_result | member_result := odrl_operator.lt_operator(dome_lo.valid_for_start_date_time(helper.entity),odrl_ro.policy_usage)],true in [member_result | member_result := odrl_operator.gt_operator(dome_lo.valid_for_end_date_time(helper.entity),odrl_ro.policy_usage)]])
}
