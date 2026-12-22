package portal.approval

import data.portal.hierarchy
import data.portal.profile
import rego.v1

# The portal calls:  POST /v1/data/portal/approval/decision
# Input examples are in the opa-inputs/ folder at the repo root (kept outside opa/ so OPA does not load them as data).
#
# Common input fields:
#   action        : "request" | "approve" | "reject" | "delegate" | "view" | "add_access"
#                   | "view_catalog" | "view_billing" | "admin" | "menu" | "set_availability"
#   user          : who is acting
#   requester     : who raised the request (approve, reject, delegate)
#   step          : "L1" | "L2" (approve, reject, delegate)
#   backup_owner  : mandatory on "request"
#   delegate_to   : target of a delegation
#   delegates     : people a step was delegated to (set by the request service, approve and reject)
#   request       : {requester, backup_owner, approvers[]} (view)
#   catalog       : catalogue id (add_access, view_catalog)
#   menu          : menu key (menu)
#   target        : the approver whose availability changes (set_availability)

default allow := false

# Any employee can browse and raise a request.
allow if {
	input.action == "request"
	input.user in hierarchy.employees
}

# Approvers of the current step can approve, reject or delegate.
# Nobody can act on their own request.
allow if {
	input.action in {"approve", "reject", "delegate"}
	input.user != input.requester
	input.user in hierarchy.step_approvers(input.requester, input.step)
}

# A person the step was delegated to can approve or reject that step.
# The request service fills input.delegates from the stored delegation.
allow if {
	input.action in {"approve", "reject"}
	input.user != input.requester
	input.user in input.delegates
}

# Global super admins can act on any request, except their own.
allow if {
	input.action in {"approve", "reject", "delegate"}
	input.user != input.requester
	input.user in data.platform.super_admins
}

# A request is visible to the requester, the backup owner, its approvers and super admins.
allow if {
	input.action == "view"
	can_view
}

can_view if input.user == input.request.requester

can_view if input.user == input.request.backup_owner

can_view if input.user in input.request.approvers

can_view if input.user in data.platform.super_admins

can_view if {
	input.request.catalogue == "people_lifecycle_catalogue"
	hierarchy.in_team(input.user, "people")
}

# Only the creator of a catalogue can add accesses to it. Super admins can too.
allow if {
	input.action == "add_access"
	input.user == data.catalogs[input.catalog].creator
}

allow if {
	input.action == "add_access"
	input.user in data.platform.super_admins
}

# A platform admin or one of the selected team's managers can create its catalogue.
allow if {
	input.action == "create_catalogue"
	input.team_id in object.keys(data.teams)
	input.user in data.platform.super_admins
}

allow if {
	input.action == "create_catalogue"
	input.user in array.concat(data.teams[input.team_id].l1, data.teams[input.team_id].l2)
}

# A catalogue is visible to members of the teams listed in its visible_to array.
# The creator, the catalogue's approvers and super admins always see it. "All teams" in the array means everyone.
# To widen it, change visible_to in data.json. In the portal that change is an
# "OPA Configurations" request in the Product catalogue, approved by L1 and L2.
allow if {
	input.action == "view_catalog"
	some id, team in data.teams
	hierarchy.in_team(input.user, id)
	team.name in data.catalogs[input.catalog].visible_to
}

allow if {
	input.action == "view_catalog"
	"All teams" in data.catalogs[input.catalog].visible_to
	input.user in hierarchy.employees
}

allow if {
	input.action == "view_catalog"
	input.user == data.catalogs[input.catalog].creator
}

allow if {
	input.action == "view_catalog"
	input.user in data.platform.super_admins
}

# The catalogue's own L1 and L2 approvers always see it.
allow if {
	input.action == "view_catalog"
	input.user in object.get(data.catalogs[input.catalog], "approvers", [])
}

# Billing & Cost is shown to the roles in data.platform.billing, and to super admins.
allow if {
	input.action == "view_billing"
	profile.can_bill(input.user)
}

# Super admin only operations, for example reading every request or the full audit log.
allow if {
	input.action == "admin"
	input.user in data.platform.super_admins
}

# Pages behind a menu, for example the OPA configuration page.
allow if {
	input.action == "menu"
	input.menu in profile.menus(input.user)
}

# Approvers mark themselves away or available. Super admins can do it for any approver.
allow if {
	input.action == "set_availability"
	input.user == input.target
	input.target in hierarchy.approvers_all
}

allow if {
	input.action == "set_availability"
	input.user in data.platform.super_admins
	input.target in hierarchy.approvers_all
}

# ---- Rules that block an otherwise allowed action ----------------------------

deny contains "backup owner is mandatory" if {
	input.action == "request"
	object.get(input, "backup_owner", "") == ""
}

deny contains "backup owner must be someone other than the requester" if {
	input.action == "request"
	input.backup_owner == input.user
}

deny contains "backup owner must be an existing employee" if {
	input.action == "request"
	input.backup_owner != ""
	not input.backup_owner in hierarchy.employees
}

allow if {
	input.action == "revoke"
	input.catalog == "people_lifecycle_catalogue"
	input.capability == "Leaver journey"
	hierarchy.in_team(input.user, "people")
}

allow if {
	input.action == "revoke"
	input.catalog == "people_lifecycle_catalogue"
	input.capability == "Leaver journey"
	input.user in hierarchy.l1(input.requester)
}

allow if {
	input.action == "revoke"
	input.catalog == "people_lifecycle_catalogue"
	input.capability == "Leaver journey"
	input.user in hierarchy.l2(input.requester)
}

allow if {
	input.action == "revoke"
	input.catalog == "people_lifecycle_catalogue"
	input.capability == "Leaver journey"
	input.user in data.platform.super_admins
}

# ---- Joiner and leaver journeys ---------------------------------------------------

# ---- The people register (people-service) -----------------------------------------

# The People team and super admins register joiners, change their details and withdraw them.
# people-service asks with action "manage_people".
allow if {
	input.action == "manage_people"
	hierarchy.in_team(input.user, "people")
}

allow if {
	input.action == "manage_people"
	input.user in data.platform.super_admins
}

# HR records someone as left (or their offer as withdrawn): they cannot raise anything any more,
# even before their leaver journey catches up.
deny contains "you are no longer with the firm" if {
	input.action == "request"
	object.get(object.get(data.people, input.user, {}), "status", "active") in {"left", "withdrawn"}
}

# Only someone in the people register as "joining" starts a joiner journey.
deny contains "only a new joiner can start a joiner journey" if {
	input.action == "request"
	object.get(input, "capability", "") == "Joiner journey"
	object.get(object.get(data.people, input.user, {}), "status", "active") != "joining"
}

# A scheduled KT is marked complete by its trainer, the attendee's L1 or L2, the People team or
# a super admin. Never by the attendee alone.
allow if {
	input.action == "complete_kt"
	input.user == input.trainer
}

allow if {
	input.action == "complete_kt"
	input.user in array.concat(hierarchy.l1(input.attendee), hierarchy.l2(input.attendee))
}

allow if {
	input.action == "complete_kt"
	hierarchy.in_team(input.user, "people")
}

allow if {
	input.action == "complete_kt"
	input.user in data.platform.super_admins
}

deny contains "the attendee cannot mark their own KT complete" if {
	input.action == "complete_kt"
	input.user == input.attendee
	input.user != input.trainer
}

deny contains "delegate_to must be an existing employee" if {
	input.action == "delegate"
	not input.delegate_to in hierarchy.employees
}

deny contains "cannot delegate to the requester" if {
	input.action == "delegate"
	input.delegate_to == input.requester
}

# ---- Final answer ------------------------------------------------------------

default permitted := false

permitted if {
	allow
	count(deny) == 0
}

decision := {
	"allow": permitted,
	"reasons": sort([r | some r in deny]),
	"approvers": approvers_for_step,
}

# Who should be asked for the step, after escalation for inactive approvers.
approvers_for_step := hierarchy.step_approvers(input.requester, input.step) if {
	input.requester
	input.step
} else := []
