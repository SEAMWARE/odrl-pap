package system

import rego.v1
import data.utils.helper as helper
import data.utils.generic as generic
import data.dspace.action as dspace_action
import data.vc.assignee as vc_assignee
import data.odrl.target as odrl_target
import data.dspace.leftOperand as dspace_lo
import data.odrl.operator as odrl_operator

default is_allowed := false

is_allowed if {
dspace_action.is_use(generic.payload)
vc_assignee.is_any
odrl_target.is_target(helper.target,"urn:example:asset:3")
odrl_operator.eq_operator(dspace_lo.membership_type(generic.subject),"full")
}
