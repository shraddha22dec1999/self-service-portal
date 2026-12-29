package portal.approval_test

import data.portal.approval
import data.portal.hierarchy
import rego.v1

# ---- People register ---------------------------------------------------------

test_people_team_can_manage_people_register if {
	approval.permitted with input as {"action": "manage_people", "user": "hr"}
}

test_super_admin_can_manage_people_register if {
	approval.permitted with input as {"action": "manage_people", "user": "super_admin_1"}
}

test_other_employee_cannot_manage_people_register if {
	not approval.permitted with input as {"action": "manage_people", "user": "shraddha"}
}

# ---- L1 and L2 come from the registered team --------------------------------

test_l1_l2_for_app_engg_members if {
	hierarchy.l1("shraddha") == ["manpreet"]
	hierarchy.l2("shraddha") == ["amit"]
	hierarchy.l1("aman") == ["manpreet"]
	hierarchy.l2("aman") == ["amit"]
	hierarchy.l1("deepesh") == ["manpreet"]
	hierarchy.l2("deepesh") == ["amit"]
	hierarchy.l1("shreya") == ["manpreet"]
	hierarchy.l2("shreya") == ["amit"]
}

test_sol_engg_team_has_active_member if {
	"aman" in data.teams.sol_engg.members
	"Sol Engg" in hierarchy.teams_of("aman")
	hierarchy.l1("aman") == ["manpreet"]
	hierarchy.l2("aman") == ["amit"]
}

# ---- Inactive approvers go one level up, then to the global super admins ----

test_inactive_l1_goes_to_l2 if {
	hierarchy.step_approvers("shraddha", "L1") == ["amit"] with data.platform.inactive as ["manpreet"]
}

test_inactive_l1_and_l2_go_to_super_admins if {
	hierarchy.step_approvers("shraddha", "L1") == ["super_admin_1"] with data.platform.inactive as ["manpreet", "amit"]
}

test_inactive_l2_goes_to_super_admins if {
	hierarchy.step_approvers("shraddha", "L2") == ["super_admin_1"] with data.platform.inactive as ["amit"]
}

# ---- A manager joins: data change only, no policy change --------------------

test_new_manager_joins_app_engg if {
	hierarchy.l1("shraddha") == ["manpreet", "new_mgr"] with data.teams.app_engg.l1 as ["manpreet", "new_mgr"]
}

# ---- A new team registers ----------------------------------------------------

test_new_team_registration if {
	new_team := {"name": "Data Eng", "l1": ["lead_a"], "l2": ["manpreet"], "members": ["dev_x"]}
	hierarchy.l1("dev_x") == ["lead_a"] with data.teams.data_eng as new_team
	hierarchy.l2("dev_x") == ["manpreet"] with data.teams.data_eng as new_team
}

test_registration_check_flags_missing_l1 if {
	bad_team := {"name": "Broken", "l1": [], "l2": ["manpreet"], "members": ["dev_y"]}
	"team broken needs at least one L1 approver" in hierarchy.violations with data.teams.broken as bad_team
}

test_registration_is_clean_for_current_data if {
	count(hierarchy.violations) == 0
}

# ---- Approvals ---------------------------------------------------------------

test_l1_can_approve if {
	approval.permitted with input as {"action": "approve", "user": "manpreet", "requester": "shraddha", "step": "L1"}
}

test_l2_cannot_approve_l1_step if {
	not approval.permitted with input as {"action": "approve", "user": "amit", "requester": "shraddha", "step": "L1"}
}

test_l2_can_approve_l2_step if {
	approval.permitted with input as {"action": "approve", "user": "amit", "requester": "shraddha", "step": "L2"}
}

test_l1_cannot_approve_l2_step if {
	not approval.permitted with input as {"action": "approve", "user": "manpreet", "requester": "shraddha", "step": "L2"}
}

test_no_self_approval if {
	not approval.permitted with input as {"action": "approve", "user": "shraddha", "requester": "shraddha", "step": "L1"}
}

test_global_super_admin_can_approve if {
	approval.permitted with input as {"action": "approve", "user": "super_admin_1", "requester": "shraddha", "step": "L1"}
}

# ---- Backup owner ------------------------------------------------------------

test_request_needs_backup_owner if {
	not approval.permitted with input as {"action": "request", "user": "shraddha", "backup_owner": ""}
}

test_backup_owner_cannot_be_requester if {
	not approval.permitted with input as {"action": "request", "user": "shraddha", "backup_owner": "shraddha"}
}

test_request_with_valid_backup_owner if {
	approval.permitted with input as {"action": "request", "user": "shraddha", "backup_owner": "aman"}
}

# ---- Delegation --------------------------------------------------------------

test_approver_can_delegate_to_any_employee if {
	approval.permitted with input as {"action": "delegate", "user": "manpreet", "requester": "shraddha", "step": "L1", "delegate_to": "aman"}
}

test_non_approver_cannot_delegate if {
	not approval.permitted with input as {"action": "delegate", "user": "aman", "requester": "shraddha", "step": "L1", "delegate_to": "amit"}
}

test_cannot_delegate_to_unknown_person if {
	not approval.permitted with input as {"action": "delegate", "user": "manpreet", "requester": "shraddha", "step": "L1", "delegate_to": "stranger"}
}

# ---- Visibility and catalogue rules -----------------------------------------

test_backup_owner_can_view if {
	approval.permitted with input as {"action": "view", "user": "aman", "request": {"requester": "shraddha", "backup_owner": "aman", "approvers": ["manpreet", "amit"]}}
}

test_unrelated_person_cannot_view if {
	not approval.permitted with input as {"action": "view", "user": "unrelated_person", "request": {"requester": "shraddha", "backup_owner": "aman", "approvers": ["manpreet", "amit"]}}
}

test_catalogue_creator_adds_access if {
	approval.permitted with input as {"action": "add_access", "user": "manpreet", "catalog": "app_engg_catalogue"}
	not approval.permitted with input as {"action": "add_access", "user": "shraddha", "catalog": "app_engg_catalogue"}
}

test_team_managers_can_create_catalogues if {
	approval.permitted with input as {"action": "create_catalogue", "user": "manpreet", "team_id": "app_engg"}
	approval.permitted with input as {"action": "create_catalogue", "user": "amit", "team_id": "sol_engg"}
	approval.permitted with input as {"action": "create_catalogue", "user": "super_admin_1", "team_id": "app_engg"}
	not approval.permitted with input as {"action": "create_catalogue", "user": "shraddha", "team_id": "app_engg"}
	not approval.permitted with input as {"action": "create_catalogue", "user": "manpreet", "team_id": "manpreet_org"}
	not approval.permitted with input as {"action": "create_catalogue", "user": "manpreet", "team_id": "missing_team"}
}

# ---- Catalogue visibility per team ------------------------------------------

test_team_member_sees_own_catalogue if {
	approval.permitted with input as {"action": "view_catalog", "user": "shraddha", "catalog": "app_engg_catalogue"}
}

test_catalogue_approver_and_team_visibility if {
	approval.permitted with input as {"action": "view_catalog", "user": "amit", "catalog": "app_engg_catalogue"}
	not approval.permitted with input as {"action": "view_catalog", "user": "unrelated_person", "catalog": "app_engg_catalogue"} with data.catalogs.app_engg_catalogue.approvers as []
}

# Changing OPA data is what makes a catalogue visible to another team.
test_widening_visible_to_shows_catalogue if {
	approval.permitted with input as {"action": "view_catalog", "user": "manpreet", "catalog": "app_engg_catalogue"} with data.catalogs.app_engg_catalogue.visible_to as ["Product", "Manpreet"] with data.catalogs.app_engg_catalogue.approvers as []
}

test_super_admin_sees_every_catalogue if {
	approval.permitted with input as {"action": "view_catalog", "user": "super_admin_1", "catalog": "app_engg_catalogue"}
}

test_people_lifecycle_catalogue_is_visible_to_people_team if {
	approval.permitted with input as {"action": "view_catalog", "user": "hr", "catalog": "people_lifecycle_catalogue"}
}

test_people_lifecycle_catalogue_is_visible_to_normal_employee if {
	approval.permitted with input as {"action": "view_catalog", "user": "shraddha", "catalog": "people_lifecycle_catalogue"}
}

test_people_team_can_request_lifecycle_journey if {
	approval.permitted with input as {"action": "request", "user": "hr", "backup_owner": "manpreet", "catalog": "people_lifecycle_catalogue"}
}

test_normal_employee_can_request_lifecycle_journey if {
	approval.permitted with input as {"action": "request", "user": "shraddha", "backup_owner": "aman", "catalog": "people_lifecycle_catalogue"}
}

test_hr_can_revoke_a_leaver_request if {
	approval.permitted with input as {"action": "revoke", "user": "hr", "requester": "shraddha",
		"catalog": "people_lifecycle_catalogue", "capability": "Leaver journey"}
}

test_manager_can_revoke_a_leaver_request if {
	approval.permitted with input as {"action": "revoke", "user": "manpreet", "requester": "shraddha",
		"catalog": "people_lifecycle_catalogue", "capability": "Leaver journey"}
}

test_unrelated_employee_cannot_revoke_a_leaver_request if {
	not approval.permitted with input as {"action": "revoke", "user": "aman", "requester": "shraddha",
		"catalog": "people_lifecycle_catalogue", "capability": "Leaver journey"}
}

# ---- Delegation: the delegate can decide, a stranger cannot -------------------

test_delegate_can_approve if {
	approval.permitted with input as {"action": "approve", "user": "someone_else", "requester": "shraddha", "step": "L1", "delegates": ["someone_else"]}
}

test_stranger_cannot_approve if {
	not approval.permitted with input as {"action": "approve", "user": "someone_else", "requester": "shraddha", "step": "L1", "delegates": []}
}

test_delegate_cannot_approve_own_request if {
	not approval.permitted with input as {"action": "approve", "user": "shraddha", "requester": "shraddha", "step": "L1", "delegates": ["shraddha"]}
}

test_leaver_l1_goes_to_l2 if {
	hierarchy.step_approvers("shraddha", "L1") == ["amit"] with data.platform.leavers as ["manpreet"]
}

test_leaver_is_not_an_employee if {
	not "shraddha" in hierarchy.employees with data.platform.leavers as ["shraddha"]
}

test_leaver_cannot_raise_a_request if {
	not approval.allow with input as {"action": "request", "user": "shraddha", "backup_owner": "aman"}
		with data.platform.leavers as ["shraddha"]
}

test_joiner_in_a_team_is_an_employee if {
	"new_person" in hierarchy.employees with data.teams.app_engg.members as ["shraddha", "new_person"]
}

