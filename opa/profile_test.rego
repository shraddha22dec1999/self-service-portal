package portal.profile_test

import data.portal.approval
import data.portal.profile
import rego.v1

test_roles if {
	profile.role("shraddha") == "employee"
	profile.role("manpreet") == "l1"
	profile.role("amit") == "l2"
	profile.role("super_admin_1") == "admin"
}

test_only_one_platform_admin if {
	data.platform.super_admins == ["super_admin_1"]
	profile.role("super_admin_1") == "admin"
}

test_menus_follow_role if {
	profile.menus("shraddha") == ["catalog", "details", "requests", "notifications", "audit"]
	"journeys" in profile.menus("manpreet")
	"journeys" in profile.menus("hr")
	not "journeys" in profile.menus("shraddha")
	"approvals" in profile.menus("manpreet")
	"create" in profile.menus("manpreet")
	not "opa" in profile.menus("manpreet")
	"opa" in profile.menus("amit")
	profile.menus("super_admin_1") == profile.menus_all
}

test_profile_for_employee if {
	p := profile.profile with input as {"user": "shraddha"}
	p.teams == ["Product"]
	p.team_ids == ["app_engg"]
	p.catalogue_teams == []
	p.approvers == {"L1": ["manpreet"], "L2": ["amit"]}
	p.billing == false
	p.known
}

test_team_manager_gets_catalogue_choices if {
	p := profile.profile with input as {"user": "manpreet"}
	p.catalogue_teams == [
		{"id": "app_engg", "name": "Product", "l1": ["manpreet"], "l2": ["amit"]},
		{"id": "sol_engg", "name": "Sol Engg", "l1": ["manpreet"], "l2": ["amit"]},
	]
}

test_billing_for_approvers_only if {
	approval.allow with input as {"action": "view_billing", "user": "manpreet"}
	not approval.allow with input as {"action": "view_billing", "user": "shraddha"}
}

test_availability if {
	approval.allow with input as {"action": "set_availability", "user": "manpreet", "target": "manpreet"}
	approval.allow with input as {"action": "set_availability", "user": "super_admin_1", "target": "manpreet"}
	not approval.allow with input as {"action": "set_availability", "user": "manpreet", "target": "amit"}
	not approval.allow with input as {"action": "set_availability", "user": "shraddha", "target": "shraddha"}
}

test_menu_and_admin_checks if {
	approval.allow with input as {"action": "menu", "user": "amit", "menu": "opa"}
	approval.allow with input as {"action": "menu", "user": "shraddha", "menu": "audit"}
	not approval.allow with input as {"action": "menu", "user": "shraddha", "menu": "create"}
	not approval.allow with input as {"action": "admin", "user": "unknown_user"}
	not approval.allow with input as {"action": "admin", "user": "amit"}
}

test_catalogue_approvers_see_it if {
	approval.allow with input as {"action": "view_catalog", "user": "manpreet", "catalog": "gov_catalogue"}
	not approval.allow with input as {"action": "view_catalog", "user": "shraddha", "catalog": "gov_catalogue"}
}
