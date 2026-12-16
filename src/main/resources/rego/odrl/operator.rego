package odrl.operator

import rego.v1

## odrl:eq
# check that both operands are equal
default eq_operator(leftOperand, rightOperand) := false

eq_operator(leftOperand, rightOperand) if leftOperand == rightOperand

## odrl:hasPart
# check that the rightOperand is in the leftOperand
default has_part_operator(leftOperand, rightOperand) := false

has_part_operator(leftOperand, rightOperand) if rightOperand in leftOperand

## odrl:gt
# check that the leftOperand is greater than the rightOperand
default gt_operator(leftOperand, rightOperand) := false

gt_operator(leftOperand, rightOperand) if leftOperand > rightOperand

## odrl:gteq
# check that the leftOperand is greater or equal to the rightOperand
default gt_eq_operator(leftOperand, rightOperand) := false

gt_eq_operator(leftOperand, rightOperand) if leftOperand >= rightOperand

## odrl:isAllOf
# check that the given sets are equal, ignoring order; a single value counts as a one-element set
default is_all_of_operator(leftOperand, rightOperand) := false

is_all_of_operator(leftOperand, rightOperand) if operand_set(leftOperand) == operand_set(rightOperand)

## odrl:isAnyOf
# check that the leftOperand is contained in the rightOperand set; a single value counts as a one-element set
default is_any_of_operator(leftOperand, rightOperand) := false

is_any_of_operator(leftOperand, rightOperand) if leftOperand in operand_set(rightOperand)

## odrl:isNoneOf
# check that the leftOperand is not contained in the rightOperand set; a single value counts as a one-element set
default is_none_of_operator(leftOperand, rightOperand) := false

is_none_of_operator(leftOperand, rightOperand) if not leftOperand in operand_set(rightOperand)

## odrl:isPartOf
# check that the rightOperand is contained in the leftOperand set
default is_part_of_operator(leftOperand, rightOperand) := false

is_part_of_operator(leftOperand, rightOperand) if rightOperand in leftOperand

## odrl:lt
# check that the leftOperand is less than the rightOperand
default lt_operator(leftOperand, rightOperand) := false

lt_operator(leftOperand, rightOperand) if rightOperand > leftOperand

## odrl:lteq
# check that the leftOperand is less or equal to the rightOperand
default lt_eq_operator(leftOperand, rightOperand) := false

lt_eq_operator(leftOperand, rightOperand) if rightOperand >= leftOperand

## odrl:neq
# check that the operands are unequal
default n_eq_operator(leftOperand, rightOperand) := false

n_eq_operator(leftOperand, rightOperand) if leftOperand != rightOperand

## odrl:regex
# check that the leftOperand matches the regular expression given as rightOperand
default regex_operator(leftOperand, rightOperand) := false
regex_operator(leftOperand, rightOperand) if regex.match(rightOperand, leftOperand)

# set of the operand's members; JSON-LD compacts a one-element list to a scalar, which becomes a one-element set.
# Kept total: for a type it misses, the set operators would be false (OPA hoists the call out of `not`).
operand_set(value) := {member | some member in value} if is_array(value)

operand_set(value) := value if is_set(value)

operand_set(value) := {value} if {
	not is_array(value)
	not is_set(value)
}
