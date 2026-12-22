package portal.profile

import data.portal.hierarchy
import rego.v1

# What the portal UI needs to know about a person. Asked by the BFF for /api/v1/me.
#   POST /v1/data/portal/profile/profile   {"input": {"user": "shraddha"}}
#
# Role: super admins are "admin". Anyone listed as an L2 in some team is "l2", else anyone
# listed as an L1 is "l1", else "employee". Menus come from data.nav: each menu lists the roles
# that see it. Super admins see every menu.

menus_all := ["catalog", "details", "requests", "notifications", "approvals", "delegation", "audit", "journeys", "create", "analytics", "opa"]

role(user) := "admin" if {
	user in data.platform.super_admins
} else := "l2" if {
	some team in data.teams
	user in team.l2
} else := "l1" if {
	some team in data.teams
	user in team.l1
} else := "employee"

menus(user) := menus_all if {
	role(user) == "admin"
} else := [m |
	some m in menus_all
	menu_allowed(user, m)
]

menu_allowed(user, m) if role(user) in object.get(data.nav, m, [])

# The People team follows every joiner and leaver, whatever their role.
menu_allowed(user, "journeys") if hierarchy.in_team(user, "people")

# The people register, published by people-service: name, title, status ("joining", "active",
# "left" or "withdrawn"), teams and, for joiners, startDate. Whether someone is leaving comes from
# their leaver journey, not from here.
person(user) := object.get(data.people, user, {"name": user, "title": "", "status": "active"})

default can_bill(_) := false

can_bill(user) if role(user) == "admin"

can_bill(user) if role(user) in object.get(data.platform, "billing", [])

team_ids(user) := sort([id |
	some id, _ in data.teams
	hierarchy.in_team(user, id)
])

can_manage_catalogue_team(user, _) if {
	user in data.platform.super_admins
}

can_manage_catalogue_team(user, team) if {
	user in array.concat(team.l1, team.l2)
}

catalogue_team_ids(user) := sort([id |
	some id, team in data.teams
	can_manage_catalogue_team(user, team)
])

catalogue_teams(user) := [{
	"id": id,
	"name": data.teams[id].name,
	"l1": data.teams[id].l1,
	"l2": data.teams[id].l2,
} |
	some id in catalogue_team_ids(user)
]

approver_for(user) := sort([team.name |
	some team in data.teams
	user in array.concat(team.l1, team.l2)
])

profile := {
	"id": input.user,
	"known": input.user in hierarchy.employees,
	"role": role(input.user),
	"teams": hierarchy.teams_of(input.user),
	"team_ids": team_ids(input.user),
	"catalogue_teams": catalogue_teams(input.user),
	"l1": hierarchy.l1(input.user),
	"l2": hierarchy.l2(input.user),
	"approvers": {
		"L1": hierarchy.step_approvers(input.user, "L1"),
		"L2": hierarchy.step_approvers(input.user, "L2"),
	},
	"approver_for": approver_for(input.user),
	"menus": menus(input.user),
	"away": input.user in data.platform.inactive,
	"billing": can_bill(input.user),
	"person": person(input.user),
	"hr": input.user in hierarchy.team_members("people"),
}
