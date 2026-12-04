package odrl.operand_test

import data.odrl.operand
import data.odrl.operator

# -----------------------
# and_operand
# -----------------------
test_and_operand_all_true if {
	query1 := operator.eq_operator("a", "a")
	query2 := operator.eq_operator("b", "b")
	query3 := operator.eq_operator("c", "c")
	operand.and_operand([query1, query2, query3]) == true
}

test_and_operand_one_false if {
	query1 := operator.eq_operator("a", "a")
	query2 := operator.eq_operator("b", "c") # false
	query3 := operator.eq_operator("c", "c")
	operand.and_operand([query1, query2, query3]) == false
}

# -----------------------
# and_sequence_operand
# -----------------------
test_and_sequence_operand_all_true if {
	query1 := operator.eq_operator(1, 1)
	query2 := operator.eq_operator(2, 2)
	operand.and_sequence_operand([query1, query2]) == true
}

test_and_sequence_operand_false if {
	query1 := operator.eq_operator(1, 2) # false
	query2 := operator.eq_operator(2, 2)
	operand.and_sequence_operand([query1, query2]) == false
}

# -----------------------
# or_operand
# -----------------------
test_or_operand_one_true if {
	query1 := operator.eq_operator("x", "y") # false
	query2 := operator.eq_operator("a", "a") # true
	query3 := operator.eq_operator("b", "c") # false
	operand.or_operand([query1, query2, query3]) == true
}

test_or_operand_all_false if {
	query1 := operator.eq_operator("x", "y")
	query2 := operator.eq_operator("a", "b")
	operand.or_operand([query1, query2]) == false
}

# -----------------------
# only_one_operand (xone)
# -----------------------
test_only_one_operand_true if {
	query1 := operator.eq_operator(1, 2) # false
	query2 := operator.eq_operator(3, 3) # true
	query3 := operator.eq_operator(4, 5) # false
	operand.only_one_operand([query1, query2, query3]) == true
}

test_only_one_operand_none_true if {
	query1 := operator.eq_operator(1, 2) # false
	query2 := operator.eq_operator(3, 4) # false
	operand.only_one_operand([query1, query2]) == false
}

test_only_one_operand_more_than_one_true if {
	query1 := operator.eq_operator("a", "a") # true
	query2 := operator.eq_operator("b", "b") # true
	query3 := operator.eq_operator("c", "d") # false
	operand.only_one_operand([query1, query2, query3]) == false
}

# -----------------------
# Undefined members, in the form OdrlMapper.LOGICAL_MEMBER_TEMPLATE renders them.
# odrl:xone members are not wrapped, so an undefined member keeps xone undefined.
# -----------------------
test_or_undefined_member_counts_as_false if {
	operand.or_operand([
		true in [member_result | member_result := operator.eq_operator(data.missing, "x")],
		true in [member_result | member_result := true],
	])
}

test_or_undefined_and_false_member_is_false if {
	not operand.or_operand([
		true in [member_result | member_result := operator.eq_operator(data.missing, "x")],
		true in [member_result | member_result := false],
	])
}

test_and_undefined_neq_member_is_false if {
	not operand.and_operand([
		true in [member_result | member_result := operator.n_eq_operator(data.missing, "x")],
		true in [member_result | member_result := true],
	])
}

# a rule, because `not` would not cover the undefined call nested in the array
xone_with_undefined_member if operand.only_one_operand([operator.eq_operator(data.missing, "x"), true])

test_xone_undefined_member_is_undefined if {
	not xone_with_undefined_member
}

test_xone_defined_members if {
	operand.only_one_operand([operator.eq_operator("x", "x"), false])
}
