package portal.lifecycle

import data.portal.hierarchy
import rego.v1

# Joiner and leaver plans. Asked by request-service (which access to request for a joiner) and
# provisioning-service (which KTs to schedule), and by the BFF for the preview on the form.
#   POST /v1/data/portal/lifecycle/joiner_plan   {"input": {"user": "ishaan"}}
#   POST /v1/data/portal/lifecycle/leaver_plan   {"input": {"user": "shreya"}}
#
# A plan is everything listed under data.onboarding (or data.offboarding) for "all", plus every
# team the person is a member of. Changing a plan is a data change, approved like any other
# OPA configuration change.
#
# access : {catalogue, capability, option, group?, choice?}. choice "equipment" means the option
#          the joiner picked on the form replaces the default one.
# kts    : {name, trainer, day}. Joiner: day counts from the start date and trainer "manager" is
#          the joiner's L1. Leaver: day counts from the last working day (negative is before),
#          the trainer is the leaver and the attendee is their backup owner.

team_ids(user) := sort([id |
	some id, _ in data.teams
	hierarchy.in_team(user, id)
])

plan_keys(user) := array.concat(["all"], team_ids(user))

items(plans, user, field) := [item |
	some key in plan_keys(user)
	some item in object.get(object.get(plans, key, {}), field, [])
]

# The same item may come from two teams: keep the first.
unique(list) := [item |
	some i, item in list
	not item in array.slice(list, 0, i)
]

plan(plans, user) := {
	"teams": [data.teams[id].name | some id in team_ids(user)],
	"access": unique(items(plans, user, "access")),
	"kts": unique(items(plans, user, "kts")),
}

joiner_plan := plan(data.onboarding, input.user)

leaver_plan := plan(data.offboarding, input.user)
