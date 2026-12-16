package odrl.operator_test

import data.odrl.operator

# -----------------------
# eq_operator
# -----------------------
test_eq_operator_true if {
	operator.eq_operator(5, 5) == true
}

test_eq_operator_false if {
	operator.eq_operator(5, 3) == false
}

# -----------------------
# has_part_operator
# -----------------------
test_has_part_operator_true if {
	operator.has_part_operator(["a", "b", "c"], "b") == true
}

test_has_part_operator_false if {
	operator.has_part_operator(["a", "b", "c"], "d") == false
}

test_has_part_operator_single_element_list if {
	operator.has_part_operator(["a"], "a") == true
}

# -----------------------
# gt_operator
# -----------------------
test_gt_operator_true if {
	operator.gt_operator(10, 5) == true
}

test_gt_operator_false if {
	operator.gt_operator(5, 10) == false
}

# -----------------------
# gt_eq_operator
# -----------------------
test_gt_eq_operator_equal if {
	operator.gt_eq_operator(5, 5) == true
}

test_gt_eq_operator_false if {
	operator.gt_eq_operator(3, 5) == false
}

# -----------------------
# is_all_of_operator
# -----------------------
test_is_all_of_operator_true if {
	operator.is_all_of_operator(["a", "b"], ["a", "b"]) == true
}

test_is_all_of_operator_false if {
	operator.is_all_of_operator(["a", "b"], ["a"]) == false
}

test_is_all_of_operator_scalars_true if {
	operator.is_all_of_operator("a", "a") == true
}

test_is_all_of_operator_scalar_vs_single_element_list_true if {
	operator.is_all_of_operator("a", ["a"]) == true
}

test_is_all_of_operator_single_element_list_vs_scalar_true if {
	operator.is_all_of_operator(["a"], "a") == true
}

test_is_all_of_operator_order_insensitive_true if {
	operator.is_all_of_operator(["b", "a"], ["a", "b"]) == true
}

test_is_all_of_operator_scalar_vs_larger_list_false if {
	operator.is_all_of_operator("a", ["a", "b"]) == false
}

test_is_all_of_operator_scalar_vs_other_single_element_list_false if {
	operator.is_all_of_operator("c", ["a"]) == false
}

# -----------------------
# is_any_of_operator
# -----------------------
test_is_any_of_operator_true if {
	operator.is_any_of_operator("a", ["a", "b"]) == true
}

test_is_any_of_operator_false if {
	operator.is_any_of_operator("c", ["a", "b"]) == false
}

test_is_any_of_operator_scalar_true if {
	operator.is_any_of_operator("a", "a") == true
}

test_is_any_of_operator_single_element_list_true if {
	operator.is_any_of_operator("a", ["a"]) == true
}

test_is_any_of_operator_scalar_false if {
	operator.is_any_of_operator("c", "a") == false
}

test_is_any_of_operator_single_element_list_false if {
	operator.is_any_of_operator("c", ["a"]) == false
}

# -----------------------
# is_none_of_operator
# -----------------------
test_is_none_of_operator_true if {
	operator.is_none_of_operator("c", ["a", "b"]) == true
}

test_is_none_of_operator_false if {
	operator.is_none_of_operator("a", ["a", "b"]) == false
}

test_is_none_of_operator_scalar_false if {
	operator.is_none_of_operator("a", "a") == false
}

test_is_none_of_operator_single_element_list_false if {
	operator.is_none_of_operator("a", ["a"]) == false
}

test_is_none_of_operator_scalar_true if {
	operator.is_none_of_operator("c", "a") == true
}

test_is_none_of_operator_single_element_list_true if {
	operator.is_none_of_operator("c", ["a"]) == true
}

# non-string operands: a matching value is never "none of"
test_is_none_of_operator_number_false if {
	operator.is_none_of_operator(1, 1) == false
}

test_is_none_of_operator_boolean_false if {
	operator.is_none_of_operator(true, true) == false
}

test_is_none_of_operator_null_false if {
	operator.is_none_of_operator(null, null) == false
}

test_is_none_of_operator_object_false if {
	operator.is_none_of_operator({"k": "v"}, {"k": "v"}) == false
}

# documents rego semantics: a call with an undefined argument is undefined, so a rule using it, like a
# generated constraint, does not hold. The rules are needed since OPA hoists call arguments out of `not`.
none_of_missing_left_operand_list if operator.is_none_of_operator(input.missing, ["a"])

none_of_missing_left_operand_scalar if operator.is_none_of_operator(input.missing, "a")

test_is_none_of_operator_missing_left_operand_list_undefined if {
	not none_of_missing_left_operand_list
}

test_is_none_of_operator_missing_left_operand_scalar_undefined if {
	not none_of_missing_left_operand_scalar
}

# -----------------------
# is_part_of_operator
# -----------------------
test_is_part_of_operator_true if {
	operator.is_part_of_operator(["x", "y"], "x") == true
}

test_is_part_of_operator_false if {
	operator.is_part_of_operator(["x", "y"], "z") == false
}

# -----------------------
# lt_operator
# -----------------------
test_lt_operator_true if {
	operator.lt_operator(3, 5) == true
}

test_lt_operator_false if {
	operator.lt_operator(5, 3) == false
}

# -----------------------
# lt_eq_operator
# -----------------------
test_lt_eq_operator_equal if {
	operator.lt_eq_operator(5, 5) == true
}

test_lt_eq_operator_false if {
	operator.lt_eq_operator(6, 5) == false
}

# -----------------------
# n_eq_operator
# -----------------------
test_n_eq_operator_true if {
	operator.n_eq_operator(5, 3) == true
}

test_n_eq_operator_false if {
	operator.n_eq_operator(5, 5) == false
}

# -----------------------
# regex_operator
# -----------------------
test_regex_operator_true if {
	operator.regex_operator("hello-world", "hello-.*") == true
}

test_regex_operator_false if {
	operator.regex_operator("hello-world", "^\\d+$") == false
}
