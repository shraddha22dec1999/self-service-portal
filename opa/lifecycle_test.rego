package portal.lifecycle_test

import data.portal.approval
import data.portal.hierarchy
import data.portal.lifecycle
import data.portal.profile
import rego.v1

# ---- Verticals ------------------------------------------------------------------

test_each_vertical_has_its_own_approvers if {
	hierarchy.l1("priya") == ["neha"]
	hierarchy.l2("priya") == ["vikram"]
	hierarchy.l1("arjun") == ["sanjay"]
	hierarchy.l2("arjun") == ["amit"]
	hierarchy.l1("karan") == ["rahul"]
	hierarchy.l1("kavya") == ["nisha"]
	hierarchy.l1("neha") == ["vikram"]
}

test_heads_of_verticals_go_to_super_admins if {
	hierarchy.step_approvers("vikram", "L1") == ["super_admin_1"]
}

test_every_team_member_is_in_the_people_register if {
	every id in hierarchy.employees {
		data.people[id].name
	}
}

# ---- Joiner plan ----------------------------------------------------------------

test_joiner_plan_combines_common_and_team_items if {
	p := lifecycle.joiner_plan with input as {"user": "ishaan"}
	p.teams == ["Product"]
	{"catalogue": "workplace_catalogue", "capability": "Laptop", "option": "Windows laptop", "choice": "equipment"} in p.access
	{"catalogue": "app_engg_catalogue", "capability": "Grant repository access", "option": "Write access"} in p.access
	{"name": "Secure coding", "trainer": "amit", "day": 5} in p.kts
	{"name": "Meet your manager: ways of working", "trainer": "manager", "day": 0} in p.kts
	not {"name": "Financial controls", "trainer": "vikram", "day": 4} in p.kts
}

test_finance_joiner_gets_finance_items if {
	p := lifecycle.joiner_plan with input as {"user": "tara"}
	{"catalogue": "finance_catalogue", "capability": "SAP Finance access", "option": "Read only"} in p.access
	{"name": "Financial controls", "trainer": "vikram", "day": 4} in p.kts
}

test_an_item_from_two_teams_is_listed_once if {
	p := lifecycle.joiner_plan with input as {"user": "aman"} with data.onboarding.sol_engg.kts as [{"name": "Secure coding", "trainer": "amit", "day": 5}]
	count([k | some k in p.kts; k.name == "Secure coding"]) == 1
}

test_leaver_plan_lists_handover_kts if {
	p := lifecycle.leaver_plan with input as {"user": "shreya"}
	{"name": "Open work and contacts", "trainer": "leaver", "day": -5} in p.kts
	{"name": "Services, repositories and on-call", "trainer": "leaver", "day": -4} in p.kts
}

# ---- Who may start a joiner journey ---------------------------------------------

test_only_new_joiners_start_a_joiner_journey if {
	approval.permitted with input as {"action": "request", "user": "ishaan", "backup_owner": "manpreet",
		"catalog": "people_lifecycle_catalogue", "capability": "Joiner journey"}
	not approval.permitted with input as {"action": "request", "user": "aman", "backup_owner": "shreya",
		"catalog": "people_lifecycle_catalogue", "capability": "Joiner journey"}
}

test_anyone_can_start_a_leaver_journey if {
	approval.permitted with input as {"action": "request", "user": "aman", "backup_owner": "shreya",
		"catalog": "people_lifecycle_catalogue", "capability": "Leaver journey"}
}

# ---- Completing KTs ---------------------------------------------------------------

test_trainer_manager_and_hr_complete_kts if {
	kt := {"action": "complete_kt", "attendee": "ishaan", "trainer": "amit"}
	approval.permitted with input as object.union(kt, {"user": "amit"})
	approval.permitted with input as object.union(kt, {"user": "manpreet"})
	approval.permitted with input as object.union(kt, {"user": "kavya"})
	approval.permitted with input as object.union(kt, {"user": "super_admin_1"})
}

test_attendee_and_strangers_cannot_complete_kts if {
	kt := {"action": "complete_kt", "attendee": "ishaan", "trainer": "amit"}
	not approval.permitted with input as object.union(kt, {"user": "ishaan"})
	not approval.permitted with input as object.union(kt, {"user": "priya"})
}

# ---- Profile ------------------------------------------------------------------------

test_profile_carries_the_person if {
	p := profile.profile with input as {"user": "ishaan"}
	p.person == {"name": "Ishaan Mehta", "title": "Graduate Software Engineer", "status": "joining", "startDate": "2026-12-24"}
	not p.hr
	q := profile.profile with input as {"user": "kavya"}
	q.hr
}
