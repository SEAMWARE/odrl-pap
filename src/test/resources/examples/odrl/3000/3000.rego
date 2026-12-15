package policy.weekday_hours_cars

import rego.v1
import data.utils.helper as helper
import data.utils.generic as generic
import data.odrl.action as odrl_action
import data.vc.assignee as vc_assignee
import data.ngsild.leftOperand as ngsild_lo
import data.odrl.operator as odrl_operator
import data.odrl.leftOperand as odrl_lo
import data.odrl.operand as odrl_operand

default is_allowed := false

is_allowed if {
odrl_action.is_read(helper.http_part)
vc_assignee.is_any
odrl_operator.eq_operator(ngsild_lo.entity_type(helper.http_part),"Test_Car")
odrl_operand.and_sequence_operand([true in [member_result | member_result := odrl_operator.gt_eq_operator(odrl_lo.day_of_week(odrl_lo.current_time),0)],true in [member_result | member_result := odrl_operator.lt_eq_operator(odrl_lo.day_of_week(odrl_lo.current_time),4)],true in [member_result | member_result := odrl_operator.gt_eq_operator(odrl_lo.hour_of_day(odrl_lo.current_time),8)],true in [member_result | member_result := odrl_operator.lt_eq_operator(odrl_lo.hour_of_day(odrl_lo.current_time),23)]])
}
