package portal.people_test

import data.portal.approval
import data.portal.hierarchy
import data.portal.lifecycle
import data.portal.profile
import rego.v1

# people-service publishes the register to data.people. Someone registered there joins the team
# named in their record without anyone editing data.teams.
zoe := {"zoe": {"name": "Zoe Fernandes", "title": "Payroll Analyst", "status": "joining", "teams": ["finance"], "startDate": "2027-02-01"}}

test_registered_joiner_belongs_to_their_team if {
	register := object.union(data.people, zoe)
	hierarchy.in_team("zoe", "finance") with data.people as register
	hierarchy.l1("zoe") == ["neha"] with data.people as register
	hierarchy.l2("zoe") == ["vikram"] with data.people as register
	hierarchy.teams_of("zoe") == ["Finance"] with data.people as register
	"zoe" in hierarchy.employees with data.people as register
}

test_registered_joiner_gets_the_team_plan if {
	p := lifecycle.joiner_plan with input as {"user": "zoe"} with data.people as object.union(data.people, zoe)
	p.teams == ["Finance"]
	some a in p.access
	a.capability == "SAP Finance access"
}

test_registered_joiner_profile if {
	p := profile.profile with input as {"user": "zoe"} with data.people as object.union(data.people, zoe)
	p.team_ids == ["finance"]
	p.person.startDate == "2027-02-01"
	p.approvers.L1 == ["neha"]
}

test_registered_joiner_may_start_their_journey if {
	d := approval.decision with input as {"action": "request", "user": "zoe", "backup_owner": "rohan", "capability": "Joiner journey"}
		with data.people as object.union(data.people, zoe)
	d.allow
}

# The register's teams add to the members list in data.teams; they never remove anyone.
test_register_teams_add_to_the_team_list if {
	hierarchy.in_team("priya", "finance")
	hierarchy.in_team("priya", "cloud") with data.people.priya as {"name": "Priya Nair", "status": "active", "teams": ["cloud"]}
	hierarchy.in_team("priya", "finance") with data.people.priya as {"name": "Priya Nair", "status": "active", "teams": ["cloud"]}
}

test_unknown_person_is_in_no_team if {
	not hierarchy.in_team("nobody", "finance")
	count(hierarchy.team_members("no_such_team")) == 0
}

test_people_team_and_super_admins_manage_the_register if {
	approval.allow with input as {"action": "manage_people", "user": "kavya"}
	approval.allow with input as {"action": "manage_people", "user": "hr"}
	approval.allow with input as {"action": "manage_people", "user": "super_admin_1"}
	not approval.allow with input as {"action": "manage_people", "user": "aman"}
	not approval.allow with input as {"action": "manage_people", "user": "manpreet"}
}

test_people_who_left_cannot_request if {
	d := approval.decision with input as {"action": "request", "user": "rohan", "backup_owner": "tara"}
		with data.people.rohan as {"name": "Rohan Das", "status": "left", "teams": []}
	not d.allow
	"you are no longer with the firm" in d.reasons
}

test_withdrawn_joiner_cannot_start_a_journey if {
	d := approval.decision with input as {"action": "request", "user": "tara", "backup_owner": "rohan", "capability": "Joiner journey"}
		with data.people.tara as {"name": "Tara Singh", "status": "withdrawn", "teams": []}
	not d.allow
}
