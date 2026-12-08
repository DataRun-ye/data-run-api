# Access scope

The words of DataRun's access model: who may do what, where, and since when. Status: LIVING. Started on 2026-12-03
with the model's first built slice, role lines, which submission review needs ([its spec, §8](../submission-review/spec.md#8-access-who-may-review)).
It holds only the words that slice uses. Decision B's words (area line, village line, named list, the dated place
map, removal markers) join with the slices that build them, together with this feature's specification and ADRs.

- The access model is the server's, authoritative, and apart from anything a phone shows (owner, 2026-11-30, N49).
  Access derives from lines by ids (owner, 2026-12-01, decision B). A role line needs no time: it is current from when
  it is written until it is ended (owner, 2026-12-03, N54), or until its optional end time passes (owner, 2026-12-07,
  N62: "access would certainly needs to expire by itself if configured to end by itself"). It has no start date.
- **Superseded 2026-12-08** (owner, N69 and N70; the design sweep's decision 2), pending the access design note and
  its vocabulary study: Line, Role line, Role, Reviewer, the admin flag in Access check, Admin, the entries on a
  line's time and end, and the bans on "grant", "permission" and "assignment (for a role)" below. N69: the code checks
  capabilities, users get grants of capabilities in a scope, and roles, if any, are named bundles defined as data.
- **Arabic** in brackets is proposed; to confirm with operations before any Arabic document or screen uses it.
  **English** labels and codes appear verbatim in operations' Arabic documents.
- **API** gives the v2 spelling where a term has one.
- Words shared with [submission review](../submission-review/CONTEXT.md) mean the same in both: activity, team,
  place, area, submission.

## Language

**Access model** (نموذج الصلاحيات):
The server's record of who may do what, where, and since when, kept apart from the phones' work interface and
decided only on the server. It is built in slices; role lines are the first.
_Avoid_: permissions system, security (Spring's configuration)

**Line** (سطر): *superseded 2026-12-08 with role lines (N69); the access design's vocabulary study names what is
written.*
One fact the admin writes in the access model, naming everything by id. Writing it and ending it are recorded, each
with who, when and why. Access derives from the lines current at the time of a request. A line is never deleted, and
its history is never rewritten.
_Avoid_: record, row, entry (a list entry), rule

**Role line** (سطر دور): *superseded 2026-12-08 (N69): not built as designed.*
A line that gives one user one role in one activity, current from when it is written until it is ended or its end
time, if it has one, passes. A user holds at most one current line of a role in an activity; giving the role again
after an end writes a new line. Its writing and its end are history, not scheduling: a line has no start date and is
never written for the future; its only time is an optional end time (N62).
API: `role-lines`; members `user`, `role`, `activity`, `reason`, `current`; `endsAt` planned with N62's build.
_Avoid_: grant, access grant (the 2026-11-25 design's word; grant also names team form grants), role binding, role
assignment (an assignment is a team's work in a place), membership (a team's), permission (as a stored thing)

**Role** (دور): *superseded 2026-12-08 (N69): no role is defined in code; a role, if any, is data.*
What a role line lets its holder do, defined by DataRun in code, never configured. One role exists: reviewer.
API: `role`, an enumeration in UPPER_SNAKE.
_Avoid_: authority (Spring's `ROLE_ADMIN` and `ROLE_USER`), group, profile

**Reviewer** (مُراجِع): *superseded 2026-12-08 (N69): "a user granted those capabilities in an activity", not a
role `REVIEWER`.*
A user who holds a current role line with role `REVIEWER` in an activity: they search that activity's submissions,
view them, read their history and the form dictionary, and write notes. What reviewers may change arrives with
submission review's changes (its spec, §8). The holders of an activity's current reviewer lines are that activity's
reviewers. API: `REVIEWER`.
_Avoid_: the operations room, the office, operations (as an actor: none is an entity); review status (not built)

**Current**:
A line is current from when it is written until it is ended or its end time passes. Every access decision reads the
current lines at the request's time; ending a line therefore takes effect at the next request, and an end time at the
first request after it. API: `current` (a list filter).
_Avoid_: active, live (a submission's word), enabled, valid (a line has no start date)

**End** (a line) (إنهاء):
Stop a line now, with a reason. The line stays, ended, with who ended it, when and why; it never becomes current
again. API: `:end`.
_Avoid_: revoke, delete, disable, suspend; expire (what a line does by itself at its end time, not a person's act)

**End time**:
An optional time written with a role line, after which the line is no longer current: access stops by itself at the
first request after it, evaluated at request time (owner, 2026-12-07, N62). Without one, the line holds until it is
ended (N54). API: `endsAt`, planned with N62's build.
_Avoid_: valid to, deadline, expiry date

**Expired**:
A role line whose end time has passed: it is no longer current. Writing the same role again for the same user and
activity first ends the expired line, with the end reason "expired", in the same transaction as the new line, so a
user still holds at most one current line of a role in an activity (owner, 2026-12-07, N62). Planned with the build:
a list shows an expired line as ended, by expiry.
_Avoid_: lapsed, inactive

**Access check** (التحقق من الصلاحية): *its admin flag superseded 2026-12-08 (N70): it takes the user id only; the one
decision point stands.*
The one server path that decides whether a user may do an action in an activity, from their current lines. It takes
the user's id, whether they are an admin, the action, the activity and the place a request concerns; today's role
lines do not limit the place. For a list, it gives the user's scope, which the list intersects with its filters.
Every v2 route that touches an activity's submissions asks it, and nothing else decides.
_Avoid_: guard (a database rule in DataRun), filter, policy engine, authorization (alone)

**Admin**: *superseded 2026-12-08 with role lines (N69); `ROLE_ADMIN`'s place is the access design's.*
An account with Spring's `ROLE_ADMIN` authority. The admin writes and ends role lines, and holds no role in any
activity unless a role line of their own gives it.
_Avoid_: superuser, administrator role (no such role exists in the access model)

**Activity**, as the access model uses it:
Every role line names one activity, and a reviewer's work stays inside it. The word's meaning is submission review's
([Activity](../submission-review/CONTEXT.md#what-is-reviewed)).

## Words to avoid

*The rows on grant, permission and binding or assignment are superseded 2026-12-08 (N69; the design sweep's decision
2), pending the access design note's vocabulary study.*

| Avoid | Why | Say instead |
| --- | --- | --- |
| grant, access grant | Team form grants drive phones; the earlier design's grants were feature-local | role line; end a line |
| permission (as a stored thing) | What is stored is a role; what a role allows is defined in code | role; "a reviewer may …" |
| authority | Spring's `ROLE_ADMIN` and `ROLE_USER` | role (the access model's); admin |
| binding, assignment (for a role) | Another product's word; DataRun's assignment is a team's work in a place | role line |
| revoke, delete (a line) | The history is kept, and a line only stops | end |
| active (a line) | Live and enabled already mean other things | current |
| valid from, valid to (for a line) | A line has no start date (owner, N54); its only time is an optional end time (owner, N62). Superseded 2026-12-07: "expiry" was avoided here, and N62 made it the word for a line passing its end time | written; end time; ended; expired |
| the operations room, the office (as an actor) | Names no one: the room is the holders of an activity's reviewer lines | the activity's reviewers |
| scope (alone) | Decision B's lines will each have one; alone it names nothing | activity; later, an area line or a named list |
