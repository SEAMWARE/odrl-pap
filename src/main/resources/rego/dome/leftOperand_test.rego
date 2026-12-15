package dome.leftOperand_test

import data.dome.leftOperand

# ---------- role() ----------
test_role_returns_roles if {
	vc := {"credentialSubject": {"rolesAndDuties": [
		{"target": "org1", "roleNames": ["Admin"]},
		{"target": "org2", "roleNames": ["User"]},
	]}}
	leftOperand.role(vc, "org1") == ["Admin"]
}

test_role_returns_multiple_roles if {
	vc := {"credentialSubject": {"rolesAndDuties": [{"target": "org1", "roleNames": ["Admin", "User"]}]}}
	leftOperand.role(vc, "org1") == ["Admin", "User"]
}

test_role_returns_undefined_for_no_match if {
	vc := {"credentialSubject": {"rolesAndDuties": [{"target": "org1", "roleNames": ["Admin"]}]}}
	not leftOperand.role(vc, "org3")
}

# ---------- current_party() ----------
test_current_party if {
	cred := {"issuer": "org1"}
	cp := leftOperand.current_party(cred)
	cp == "org1"
}

# ---------- owner() ----------
test_owner_returns_owner_id if {
	related := [
		{"id": "1", "role": "Owner"},
		{"id": "2", "role": "Member"},
	]
	leftOperand.owner(related) == "1"
}

test_owner_returns_undefined_for_no_owner if {
	related := [
		{"id": "2", "role": "Member"},
		{"id": "3", "role": "Contributor"},
	]
	not leftOperand.owner(related)
}

# ---------- valid_for_end_date_time() ----------
test_valid_for_end_date_time if {
	entity := {"validFor": {"endDataTime": "2026-01-16T12:00:00Z"}}
	t := leftOperand.valid_for_end_date_time(entity)
	time.parse_rfc3339_ns("2026-01-16T12:00:00Z") == 1768564800000000000
}

# ---------- valid_for_start_date_time() ----------
test_valid_for_start_date_time if {
	entity := {"validFor": {"startDataTime": "2026-01-16T10:00:00Z"}}
	t := leftOperand.valid_for_start_date_time(entity)
	t == 1768557600000000000
}

# ---------- related_party_roles() ----------
test_related_party_roles_several_parties if {
	entity := {"relatedParty": [
		{"id": "1", "role": "Owner"},
		{"id": "2", "role": "Seller"},
	]}
	leftOperand.related_party_roles(entity) == ["Owner", "Seller"]
}

test_related_party_roles_no_parties if {
	leftOperand.related_party_roles({"relatedParty": []}) == []
}

# ---------- valid_for_*_date_time() on the TMF DateTime and the legacy DataTime fields ----------
valid_for_cases := {
	"DateTime": {"validFor": {"startDateTime": "2026-01-16T10:00:00Z", "endDateTime": "2026-01-16T12:00:00Z"}},
	"DataTime": {"validFor": {"startDataTime": "2026-01-16T10:00:00Z", "endDataTime": "2026-01-16T12:00:00Z"}},
	"DateTime preferred": {"validFor": {
		"startDateTime": "2026-01-16T10:00:00Z", "endDateTime": "2026-01-16T12:00:00Z",
		"startDataTime": "2000-01-01T00:00:00Z", "endDataTime": "2000-01-01T00:00:00Z",
	}},
}

test_valid_for_start_date_time_fields[name] if {
	some name, entity in valid_for_cases
	leftOperand.valid_for_start_date_time(entity) == 1768557600000000000
}

test_valid_for_end_date_time_fields[name] if {
	some name, entity in valid_for_cases
	leftOperand.valid_for_end_date_time(entity) == 1768564800000000000
}

test_valid_for_undefined_without_field if {
	not leftOperand.valid_for_start_date_time({"validFor": {}})
	not leftOperand.valid_for_end_date_time({"validFor": {}})
}
