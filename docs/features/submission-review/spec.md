# Submission review: specification

Status: build step 2 (§12) is released: the submission lock, and conflict detection behind its switch, since 6.5.7;
the deleted-copy rule and the exact read of the stored document since 6.5.8. Switched on, detection passed a live
check on staging on 2026-11-27. Steps 3 to 7 are designed, not built; step 3 (§3.1, §3.2, §8) was designed again on
2026-12-03 from the owner's later decisions. The words are those of [CONTEXT.md](CONTEXT.md) and, for access, of
[access scope's glossary](../access-scope/CONTEXT.md).
The v2 conventions this feature uses are built on `develop` and described in [api-v2.md](../../agent-context/api-v2.md);
this document adds what is particular to the feature.

**Superseded in part, 2026-12-07.** The owner approved the design for submissions and its sequence (N63;
[submissions](../submissions/README.md)). Search no longer reads the feed, which is parked: it reads the journal's
heads in the canonical format, after step C (measured, step M). Reading (role lines, view, history, notes) comes after
R1; changes (build steps 4 and 5) after step C, in the canonical format, so no write direction back to stored places is
built. Each part affected says so in one line, and each step is designed again in its own design note before it is
built.

**Revised 2026-12-08** (engineering, the design sweep's decision 1): reading (view, history, notes, the form
dictionary) comes after step C, beside search, not after R1. Built earlier, its v2 members would carry phone-format
leftovers (§3.2) and key fields by data-element id before N4 is settled, and v2 never removes a member; gate A turns
reading on only with the changes, which come after C anyway.

**Superseded 2026-12-08** (owner, N69 and N70; the design sweep's decision 2), pending the access design note: role
lines, the role `REVIEWER`, the `role-lines` routes and switch, `access.role_line`, and the access check's admin flag,
wherever this spec names them (§2's requirement 7, §3, §8, §9, §12). Reading and changes ask the access API whether
the caller may do an action in a scope, and for the caller's scope in a list; no role name reaches a route, a
contract or a schema (N70).

**Origins.** Each decision is labelled **owner** (the owner's answer or direction, dated: evidence of intent),
**operations** (a fact of operations' work) or **engineering** (practice, measured debt, safety). Counts come from
read-only measurements on a production clone holding 67,176 submissions (November 2026).

## 1. The problem

Operations review submissions every day, and need to change the submissions of any form, not only those that use
lists (owner, 2026-11-25). Today only the admin can change a submission, through v1 routes that skip the upload
checks, record no reason, and are undone by the next phone re-send. Nothing moves or splits a submission. The
admin's tools use this API first; a screen for operations follows (owner, 2026-11-25).

### 1.1 The review cases (owner, 2026-11-25)

| Case | What a user needs | Why it is hard today | Capability |
| --- | --- | --- | --- |
| Correcting household data, in any row of any form | Change a value; pick the right list entry; remove a row recorded twice; undo | Only an admin re-send of the whole submission. A row can be found only in raw JSON | Search, view, edit |
| Changing campaign days | Select the wanted day option, like any other value | As above | Edit (`setValue`) |
| Moving wrongly recorded households between villages | Move a whole submission, or split rows into a new one | No route. Operations delete the submission and the team leader re-enters up to 250 names on a phone: new ids, new list entries (now listed twice), lost history, and rows recorded twice while both copies exist | Move, split |
| Resolving what was recorded twice | Decide recorded twice or served twice; remove the extra row or delete the extra submission; keep the decision | Admin delete only: whole submissions, no reason, phones never told, and a later re-send still changes the deleted submission. Past campaigns kept the decisions in spreadsheet columns | Search by entry; `removeRow` or delete with a reason; a note; history |
| Reconciling warehouse quantities | Fix a typo; record a difference that happened or was found later | No server-side edit, and no running balance anywhere | Edit for a typo; an adjustment for a real difference |

Decisions on the cases (2026-11-25):

- Changing campaign days is a plain `setValue`, like any other value (owner).
- Rows go into another submission only by a split into a new one. Moving rows into an existing submission is not
  built: no case needs it, an org unit can hold several submissions, and analytics aggregates by user, team,
  assigned village and houses (owner).
- A warehouse typo is an edit, and history keeps the original. A difference that happened or was found later (a
  loss, damage, a recount) is an adjustment: a new submission with a signed quantity and a reason, in the
  activity's stocktake form or an adjustment row type that operations configure. Balances stay sums derived from the submissions; no
  stock engine is built (engineering, on the owner's answer). A field that must take negative numbers needs a
  signed value type: a form-configuration change by operations, with no code here.

### 1.2 Constraints

**C1. Phones work offline.** They push submissions and never download them, so a server-side change never reaches
a phone and the team keeps seeing its own copy. A re-send carries the whole document and no version. After any
failure a phone forgets that the server holds the submission. Apps 5.2 and 5.3, on the legacy route, send rows
without ids, and the server mints new ids at every re-send. Today a move or a handover can make the original team's
copies fail (E4124, E4114, E4122). Most later copies are retries: 96.6% of re-sends arrive within an hour of the
previous change.
So: the server answers `updated` to every upload item and decides alone, from the journal, whether a copy is an
unchanged re-send or a conflict; nothing a server-side change does may fail an upload item; a copy without row ids is
never matched row by row; teams learn of server-side changes by other channels until an app release can show them.

**C2. List entries stay where they are.** Phones pick entries from an org unit's list. An upload's entry must belong
to the submission's org unit (E4119) and appear at most once per field in a submission (E4118); a new name becomes
an entry in the assignment's org unit (E4120). Entries never move or retire: a phone's catalog sync fails when an
entry it holds comes back under another org unit, and a team holds a median of 21 villages' catalogs. Nothing
checks a household served in two submissions; listed twice, served twice and links belong to the lists feature.
So: no change re-homes an entry; only accept creates entries, in the copy's own org unit, as the phone's upload
would have; rows keep their entries through moves and splits, and entries outside placement are reported and
tracked; `setEntry` picks an entry of the submission's current org unit.

**C3. Placement is an assignment.** It binds a team, an org unit and an activity, and an org unit can have two
teams' assignments. Phones authorize by team scope and team form grants.
So: a move stays inside one activity, as review access is per activity (§8), and its destination is an assignment
that carries the form.

**C4. Tall and events are DataRun's derived tables until the feed replaces them.**
*(Superseded 2026-12-07: the feed is parked and replaces nothing (N63); tall and events never shape the core, and their
exit is in the [exit register](../../agent-context/legacy-seams.md#exit-register). Whether clears and row removals still
wait on them is decided in the changes' design note, under that rule.)* For each change the ETL upserts every present
value with the current placement, marks events deleted on a delete and unmarks them on the next update, and never
removes a value or a row. On a row it already holds, tall keeps the old `submission_id`, `submission_uid` and
serial, while events updates them.
So: the ETL's split re-attribution makes tall's update set those three columns too (one statement, with a test);
row ids are unique across live submissions, so only split rows move. Clears and row removals wait for the feed.

**C5. One ordered journal.** Since 6.5.6 every change is one revision, written with one outbox row in the change's
transaction. So a split writes a revision and an outbox row for each of its two submissions in one transaction,
history shows lineage, and the base version comes from the journal.

**C6. Access.** Today only the admin role changes submissions, and it also changes users, teams and forms;
team form grants drive phones. So: who may review an activity is access, decided on the server by DataRun's access
model from role lines by ids, apart from team form grants (§8); an admin reviews only through a role line of
their own.

## 2. Requirements

| # | Requirement | Origin |
| --- | --- | --- |
| 1 | Search the submissions the caller may review, of any form and activity, by any of: activity, form, team, place or area, created time, creator, and any field's value, inside repeated rows too; deleted ones on request; no required filter; pages newest first, no totals | owner, 2026-11-25; 2026-12-03 (N52, N53); engineering |
| 2 | View one submission: current state, version as `ETag`, history from the journal with actors by user id, and notes | owner, 2026-11-25; 2026-12-03 |
| 3 | Change any element: values, rows, the picked entry, the placement (move), rows into a new submission (split), delete and restore | owner, 2026-11-24 and 2026-11-25 |
| 4 | Record every change with who (a durable user id), when, why (a required reason) and its version | owner, November 2026; engineering (a required reason, as in clinical data capture) |
| 5 | Keep a phone's changed copy aside after a server-side change, for a person to resolve; an unchanged re-send changes nothing; the phone is answered `updated` | owner, 2026-11-24; refined by engineering, 2026-11-25 |
| 6 | Run no form rules on the server; validate value types, option codes, mandatory fields, row shape and list entries | owner, 2026-11-24 |
| 7 | Who may review an activity is access, on the server: a reviewer role line by ids, current from when it is written until it is ended or its optional end time passes, both recorded with who, when and why; one per activity to start, with room for reviewers limited to an area; no hardcoded approval workflow | owner, 2026-11-25; 2026-11-30 (N49); 2026-12-03 (N52, N54); 2026-12-07 (N62) |
| 8 | Move and split for any form; no moving rows into an existing submission | owner, 2026-11-25 |
| 9 | DataRun's reporting reads the current state through the feed, deleted records included. *Superseded 2026-12-07: the feed is parked; what DataRun's reports read waits on the owner's answer* | owner, 2026-11-25; 2026-12-01; superseded 2026-12-07 (N63) |
| 10 | Ids are opaque strings, never the uid | owner, 2026-11-24; engineering, 2026-11-25 |
| 11 | The wire format is not the storage format; ordinary change stays inside v2 | owner, 2026-11-24 |
| 12 | Installed phones never break, and no upload item fails because of a server-side change | engineering |
| 13 | Changes are reversible; resolving a conflict never drops server-side edits silently; a split never duplicates a row or a value | engineering |
| 14 | Search is made fast with indexes, never with a rule the user meets; a statement timeout is the server's only safeguard | owner, 2026-12-03 (N53); engineering |
| 15 | Deployment and activation are separate | engineering |
| 16 | No values, reasons, notes or logins in logs; this feature's tables are internal, and DataRun publishes data only through the feed (parked since 2026-12-07, N63) | engineering; owner, 2026-11-25; 2026-12-01 |
| 17 | List entries are never re-homed | engineering |
| 18 | Things that happen later are new submissions; the past is never rewritten | engineering, on the owner's answer, 2026-11-25 |

## 3. The capability set

Every changing method takes `If-Match`, an `Idempotency-Key`, a required `reason` and an optional `dryRun` (§9,
R4). Every method has one activation switch, and a switched-off method answers 422 `method-not-enabled` (*404 since
2026-12-08: [api-v2.md's status rule](../../agent-context/api-v2.md#errors), the design sweep's decision 5*). Inside
`:edit`, each edit operation has its own switch too, checked after the method's: a request naming a switched-off
operation is refused whole with 422 `operation-not-enabled`, pointing at that operation (engineering, 2026-11-25).
Conflict detection is a requirement of every change switch, so no change can be turned on before it.

Who may use each capability is decided by the access check (§8). "Changers" are the activity's reviewers, unless
build step 4 gives changing a role of its own.

| Capability | Method | Who | Revision: kind / command | Gate |
| --- | --- | --- | --- | --- |
| Search | `POST /api/v2/submissions:search` | reviewer | — | A |
| View | `GET /api/v2/submissions/{id}` | reviewer | — | A |
| Form dictionary | `GET /api/v2/forms`; `GET /api/v2/forms/{id}/versions/{number}` | any reviewer; admin | — | A |
| History | `GET /api/v2/submissions/{id}/revisions`; `…/revisions/{version}` | reviewer | — | A |
| Notes | `GET`, `POST /api/v2/submissions/{id}/notes`; `GET …/notes/{noteId}`; `POST …/notes/{noteId}:withdraw` | reviewer; withdraw: the note's author | none | A |
| Edit | `POST /api/v2/submissions/{id}:edit` | changer | `UPDATE` / `EDIT` | per operation |
| Move | `POST …/{id}:move` | changer | `UPDATE` / `MOVE` | A |
| Split | `POST …/{id}:split` | changer | source `UPDATE` / `SPLIT`; new `CREATE` / `SPLIT` | A, once the split re-attribution is in production |
| Delete | `POST …/{id}:delete` | changer | `DELETE` / `DELETE` | A |
| Restore | `POST …/{id}:restore` | changer | `RESTORE` / `RESTORE` | A |
| Conflicts | `GET /api/v2/conflicts`; `GET …/{id}/conflicts/{conflictId}`; `POST …:keep`; `POST …:accept` | reviewer reads; changer decides | accept: `UPDATE` / `CONFLICT_ACCEPT`; keep: none | A |
| Role lines | `GET`, `POST /api/v2/role-lines`; `GET …/{id}`; `POST …/{id}:end` | admin; a user reads their own | — | its own switch, before gate A |

| Edit operation | What it does | Gate |
| --- | --- | --- |
| `setValue` | Sets a field's value, at the top level or in a row | A |
| `setEntry` | Picks another list entry in a row's field | A |
| `restoreRow` | Puts a removed row back from a named revision | A |
| `clearValue` | Clears a field's value | B |
| `removeRow` | Takes a row out of the current state | B |
| `addRow` | Adds a row; later, by need | — |

**Validation** (owner, 2026-11-24: no form rules run on the server; each edit records `formRules: NOT_RUN`):

- **`setValue`, `clearValue`.** The value type and option code of the field in the pinned form version are checked;
  option values are stored as codes. The field must exist in that version, or its value must already sit at a path
  another version of the form defines. Clearing is `clearValue`, never `setValue` with null. Clearing a mandatory
  field answers 422 `mandatory-field-empty` unless `overrideMandatory` is set; the override is recorded with the
  reason.
- **`setEntry`.** The entry exists, belongs to the submission's current org unit, and is not in another row of the
  submission at that field (E4118); otherwise 422 `entry-outside-placement` or `entry-already-in-submission`. A
  household used in another submission of the activity is reported, not refused: whether it was served twice is a
  person's decision. It never creates an entry.
- **`removeRow`, `restoreRow`.** A removed row leaves the current state and stays in history. `restoreRow` puts it
  back from a named revision with the same id. It is refused with 409 `row-live-elsewhere` while that row id is live
  in any submission of the lineage (I5), and with 422 `entry-already-in-submission` while its entry now sits in
  another row at that field.
- **`addRow`** (later): a new row id, every mandatory field of the new row, and entries that exist in the org unit.
- **Reported, not enforced:** issues already elsewhere in the document.
- **Row ids are stored by the changes that write the document** (engineering, 2026-11-25). Every server-side change
  that writes the document, an edit, a split or an accept, stores in the same revision the shown id of each row
  lacking a unique stored id: its derived id, or the `|<attempt>` id of a row whose id an earlier row already has.
  So a server-side change never changes a row id, rows without ids that an accept brings in included. Move, delete
  and restore never write the document and store nothing; derived ids depend on neither placement nor deletion.
  The feed's `id_origin` turns `STORED`, with the same value, at the first change that stores the id.
- **What still changes row ids:** a phone upload that applies replaces the document, as today. Apps from 6.0 send
  their rows' ids; for rows sent without ids (apps 5.2 and 5.3), the legacy route mints new ones. With conflict
  detection on, such a copy is kept aside whenever a server-side change exists after its base version, so this
  applies only to uploads with no server-side change since their base.

### 3.1 Search

*Superseded in part, 2026-12-07 (N63): search reads the journal's heads in the canonical format, not the feed's
tables, and is built after step C ([submissions, Reads](../submissions/README.md#reads)). Superseded with it: the
indexes on the feed, `asOf`, the 503 `search-unavailable`, and "Where it reads" below. The request, the scope, paging,
the safeguard and the target stand until search's design note checks them again.*

A reviewer searches the submissions they may review, by anything, at any time (owner, 2026-12-03, N53). Every member
of a search is optional; the caller's access scope applies by itself; answers come in pages, newest first. Speed is
engineering's work, done with indexes on the feed's tables, never with a rule the user meets. Search matches inside
repeated rows (owner, 2026-12-03, N52). It is a safe read and changes nothing.

**The request** (owner, 2026-12-03, for the filters; engineering, 2026-12-03, for the rest):

```http
POST /api/v2/submissions:search?limit=50
{"activity": "…c4", "area": "…d2", "createdFrom": "2026-12-03T00:00:00Z",
 "where": [{"field": "…m1", "op": "ge", "value": 8}, {"field": "…e5", "op": "eq", "value": "…n7"}],
 "fields": ["…h3"]}
```

| Member | Meaning |
| --- | --- |
| `activity` | One activity |
| `form` | One form |
| `team` | The team of the assignment the work was done under (decision A3), never the team the submission stores |
| `place` | Exactly this place |
| `area` | This place and every place under it, on the place map as it is now; not with `place` |
| `createdFrom`, `createdTo` | Created at or after, and before (`created`, below) |
| `creator` | The creator's user id. A submission that stores no creator (the 8,018 migrated from MongoDB) never matches one |
| `showDeleted` | `false` by default; `true` includes deleted submissions, each marked `deleted: true` |
| `where` | Conditions on field values, below |
| `fields` | Field ids whose values come back with each submission and each matching row |

- **`{}`** answers the newest submissions the caller may review.
- **Scope** (owner, 2026-12-03, N53; engineering). The results are the intersection of the filters with the caller's
  current role lines (§8): today, the activities they review. A filter outside that scope matches nothing, with no
  403, and a caller with no current line gets an empty page. When role lines can be limited to an area, the same
  intersection narrows by place, and the request does not change.
- **Paging** is v2's ([api-v2.md, Paging](../../agent-context/api-v2.md#paging)): `limit` and `cursor` are query
  parameters, and the body holds the filters, sent again with each page. A cursor holds only the list and the
  position (created, id), never a filter (§12, step 3's prerequisites). The order is newest created first, then by id;
  a submission's `created` never changes, so pages stay stable while new submissions arrive. No totals.
- **Only a POST.** Conditions hold submitted values, and a URL reaches the proxy's and the server's access logs. One
  route also keeps one contract: there is no `GET /api/v2/submissions` list (engineering, 2026-12-03). The body is
  bounded as a command's is, at 1 MB (413 `payload-too-large`).
- **`created`** is when the server stored the submission, `data_submission.created_date`: an upload's receipt, a
  go-live release's time, or a split-off's split time. Entered times (the phone's) are shown, not filtered, for now.

**The answer:** `{"items": [...], "next": …, "asOf": …}`.
- Each item: `id`, `version`, `deleted`; `form` and `activity` as `{id, code, name}`, `formVersion` as
  `{id, number}`; `team` and `place` as `{id, code, name}`, `assignment` as `{id}`, each null when the placement names
  none; `creator` as `{id, name}` or null; `created`, `enteredStart`, `enteredEnd`; `values`, the top-level values of
  `fields`; and `matchedRows`, each `{id, section, values}`.
- **`version`** is the version search last saw, which may trail the submission's own by the feed's lag; view (§3.2)
  always shows the current one.
- **`asOf`** is the feed's complete-through time, read in the same snapshot as the results: every change recorded up
  to it is in them.

**Conditions** (engineering, 2026-12-03). Each is `{"field", "op", "value"}`, and all must hold. Values are the feed's:
references by id (an option, a list entry, a team, a place, a user), never by code, label or uid.

| Field value type | Ops | `value` |
| --- | --- | --- |
| Numbers and integers | `eq`, `ne`, `lt`, `le`, `gt`, `ge`, `in`, `isNull`, `notNull` | A number; an array for `in` |
| Dates, date-times, times | `eq`, `ne`, `lt`, `le`, `gt`, `ge`, `isNull`, `notNull` | Text in the type's ISO form |
| Booleans and yes/no | `eq`, `isNull`, `notNull` | `true` or `false` |
| Texts | `eq`, `ne`, `in`, `contains`, `isNull`, `notNull` | Text; `contains` ignores case |
| One option; a list entry, team, place or user | `eq`, `ne`, `in`, `isNull`, `notNull` | An id; an array of ids for `in` |
| Several options | `contains` (holds this option), `in` (holds any of these), `isNull`, `notNull` | An option id; an array for `in` |
| Any other type | `isNull`, `notNull` | none |

- **A field id spans forms and versions.** A condition applies to every form version that places its field, with or
  without `form`. Each submission's value is typed by the submission's own form version, or, where that version does
  not place the field, by the newest version of its form that does. A condition holds only in submissions whose form
  places the field with a type its op and value fit.
- **422 `validation-failed`,** pointing at the condition, only when nothing can type it: no form version places the
  field, or none of the types the field has takes the op and value. The value is never repeated.
- `ne` and the comparisons need a value: an absent value satisfies only `isNull`.
- A value that does not parse as its type, or a reference that names nothing (kept apart, as the feed keeps it),
  satisfies only `notNull`.
- Dates and times compare as the phone wrote them, without time zones: a date by its calendar date, a date-time by
  its date and time.

**Inside repeated rows** (owner, 2026-12-03: from the start; engineering, 2026-11-25, kept). For each submission, by
the sections of its own form:
- a condition holds in a container that holds a value of its field: the submission's top level, or one row;
- conditions on fields of the same repeating section hold in the same row;
- a condition on a nested section's field holds in a row under a row that satisfies the enclosing section's
  conditions, when there are any;
- conditions on unrelated sections each need some row;
- only the rows of the current state match, as view shows them, a deleted submission's included (its rows stay in its
  current state; §10);
- `matchedRows` lists the rows that satisfy their section's conditions in a match;
- "no row such that" is not built; it is an additive op later.

Example, with invented ids. A household form has a repeating section of households (members `…m1`, list entry
`…e5`) and, under each, a repeating section of persons (age `…g2`). Then:
- `members ge 8` and `entry eq …n7` hold only in a household row that has both;
- `members ge 8` and `age lt 1` hold only when a household of 8 or more has a person under one in its own rows;
- `{"where": [{"field": "…e5", "op": "eq", "value": "…n7"}]}`, with nothing else, finds that household in every form
  and activity the caller reviews, wherever its rows are now, after a move or a split included.

**Speed, and the one safeguard** (owner, 2026-12-03, N53; engineering):
- There is no required filter, no cap on an area or a time range, and no count of conditions, values or fields.
- Every search runs in a `READ ONLY`, `REPEATABLE READ` transaction, so its results and `asOf` come from one snapshot.
- A statement timeout, a setting proposed at 5 s, is the server's safeguard: when it fires the answer is 503
  `search-timeout`, whose detail says the search was too slow and a filter would help.
- **The target:** p95 under 1 s for common shapes, measured on a production clone (§12). A shape that misses gets an
  index or another physical change, never a rule the user meets.

*(Superseded 2026-12-07: see this section's first note.)* **Where it reads** (engineering, 2026-12-03): the
[feed](../submission-feed/README.md)'s tables, DataRun's own current-state read model of submissions, read as its
contract publishes them ([contract §13](../submission-feed/contract.md#13-reading-the-feed)).
- **One value model.** Values are the published state of each submission: the normalizer's values, references
  resolved to ids, built by one builder for the feed and for view (§3.2). No second reading of stored values is
  written in SQL.
- **Placement by ids.** Activity, team, place, assignment and creator are id columns of `feed.submission`; rows are
  records of `feed.submission_row` with their section and parent, so row conditions are joins.
- **Indexes on the read model, never on the upload path.** The publisher maintains them, in the ETL's transaction
  after the upload's own; `data_submission` gains none. Planned, in the feed's schema, each kept only if build step 3's
  measurement shows it earns its cost:
  - B-trees on `feed.submission`: (created, id); (activity, created, id); (activity, form, created, id); (team,
    created, id); (subject, which is the place, created, id); (creator, created, id), all newest first. They hold only
    columns a rewrite leaves alone, so a rewrite that changes no value stays HOT;
  - `jsonb_path_ops` GIN indexes on `field_values` of both tables, for equality conditions.

  **Their cost:** a rewrite that changes a value is not HOT. It writes a new tuple and a new entry in every index of
  its table, the B-trees included, and the GIN's entries for the changed values. That cost falls on the publisher,
  inside the ETL's transaction, so step 3 measures the ETL's throughput as well as the feed's WAL.
- **What it costs otherwise.** Results trail committed changes by the feed's lag (target: 2 minutes at p95 at a
  campaign peak; the ETL's own lag is 28 s at p95), which `asOf` shows. Search needs the feed switched on and its first
  publication complete: until the feed has a complete-through time it answers 503 `search-unavailable`, and gate A
  waits for it (§12).
- **Areas** expand to their places through the placement resolver's seam, on the place map as it is now. The largest
  area is one of the measured shapes.
- **Rejected** (engineering, 2026-12-03):
  - SQL on `data_submission`: a second reading of stored values in SQL (option labels, codes and uids, value types,
    rows inside each document), uid-keyed placement, and new indexes that every upload would maintain;
  - narrowing on `data_submission` and filtering with the normalizer in Java: no second reading, but every candidate's
    whole document is read and normalized, so a page costs as many documents as it scans;
  - a read model of this feature's own: a second copy of the feed's current state, with a second publisher.
- **A test** holds the search's results, submissions and matching rows, equal to a reference evaluator that applies the
  same conditions to the published state of each submission, on generated and clone-shaped data.

### 3.2 View, history, notes and the form dictionary

*Superseded 2026-12-08 for its timing and its members (engineering, the design sweep's decision 1): designed again
after step C and N4, in canonical terms only. The phone-format members below (`unmappedValues`, `unresolvedValues`,
`valueIssues`, derived row ids, `LOGIN_WITHHELD`) and fields keyed by data-element id are not published in v2.*

Every route here asks the access check (§8) with the submission's own activity: 404 `not-found` for an unknown id,
403 `forbidden` for a submission outside the caller's reviewer lines. Deleted submissions are viewed like any other,
marked `deleted: true`.

**View:** `GET /api/v2/submissions/{id}` (engineering, 2026-12-03).
- **Read** from the submission's head in the journal, through the reader the feed's publisher uses
  (`StoredSubmissionJdbcReader`), then through the **published-state builder**: the one module, in
  `submission.normalized`, that turns a stored state into published values (the normalizer, references resolved to
  ids, unmapped and unresolved values kept apart, the username marker). The feed's publisher, view, history and a
  revision's detail all use it (§12, step 3's prerequisites). So view is always current, and equal to the feed's
  record of that version by construction.
- **Version:** the head's version (equal to `lock_version`), as a strong `ETag: "4"` and as `version`. It is the
  version every change of build step 4 sends back in `If-Match`.
- **The answer:**
  - `id`, `version`, `deleted`, `hasOpenConflict` (an open conflict exists), `noteCount` (notes not withdrawn);
  - `form`, `activity`, `team` and `place` as `{id, code, name}`, `formVersion` as `{id, number}`, `assignment` as
    `{id}`, `creator` as `{id, name}`, each null when the stored submission names none; `created`, `enteredStart`,
    `enteredEnd`;
  - `values`: the top-level values, keyed by field id; `rows`: each `{id, idOrigin, section, parent, index, values}`
    in stored order, nested rows naming their parent row;
  - `unmappedValues` (by data path) and `unresolvedValues` (by field id), for the top level and in each row, as the
    feed keeps them; a username that names no user shows the marker `LOGIN_WITHHELD`, as in the feed;
  - `valueIssues`: `{field, row, issue}` for each value that does not parse as its type, the value itself shown as
    stored;
  - `references`: each option, list entry, team, place and user that a value names, once, as `{code, name}` by kind
    and id.
- **Ids** are opaque strings, never a uid ([api-v2.md, Ids](../../agent-context/api-v2.md#ids)). The submission's own
  references are expanded in place; values hold only ids, as in the feed, with their names in `references`. A user is
  `{id, name}`, never a login.
- **Row ids** are as the feed shows them: stored, or derived (`idOrigin: "DERIVED"`) for a row without a unique stored
  one. A derived id changes when an earlier sibling leaves, until build step 4's first change of the submission
  stores it.

**History:** `GET /api/v2/submissions/{id}/revisions`, newest first, paged by version; `…/revisions/{version}`
(engineering, 2026-12-03).
- **Each revision:** `version`; `kind` and `command`, open enumerations to which build steps 4 and 5 add values;
  `actor`, the user as `{id, name}`, or null with `system` (`MIGRATION`) for a system command; `onBehalfOf`, the
  uploader a release or an accept acted for; `reason`; `recorded`; and `differences`.
- **Differences** against the revision before it, by field id and row id: each value set, changed or cleared, with
  `before` and `after` (null for no value); rows added and removed; placement, deleted state, progress status and form
  version where they changed. A baseline that starts the history has none; a gap repair's baseline shows what changed
  across the gap, by no known actor.
- **What it shows as it was:** an unchanged re-send is a revision with no differences. A copy sent without row ids
  (apps 5.2 and 5.3, on the legacy route) got new row ids at each re-send, so history shows every row removed and
  added again.
- **`…/revisions/{version}`** answers that revision with the submission's state at that version, as view would have
  shown it then.
- **Read** from the journal through its own package, each revision's state built once by the published-state
  builder; placements read through the placement resolver, actors' names through the user reader. Pages are v2's, 50
  revisions by default.

**Notes** (engineering defaults, 2026-12-03, not objected to by the owner):
- **A note** is a reviewer's plain remark on a submission, or on one of its rows (`row`), of at most 2,000 characters,
  with its author's user id and the time.
- **Who:** every reviewer of the submission's activity reads its notes and writes notes; there is no separate right
  (§8).
- **Append-only:** a note is never edited or deleted. Its author may withdraw it, with a reason. A withdrawn note
  stays, with its text, marked `withdrawn` with when and why, and lists with the others.
- **Not a change:** a note makes no revision, changes no version and causes no conflict. There is no
  question-and-answer workflow (owner, 2026-11-25).
- **A row** is named by its id at the time. A row that later leaves the current state keeps its notes. A note on a
  row that a split moves stays on the source submission, where it was written; whether build step 5 also shows it on
  the split-off is that step's decision, and this is the seam it uses.
- **Routes:** `GET /api/v2/submissions/{id}/notes` (oldest first, paged; `row` filters one row's);
  `GET …/notes/{noteId}`; `POST …/notes` with `{text, row}` and an `Idempotency-Key`, answering 201 with `Location`
  and `ETag: "0"`; `POST …/notes/{noteId}:withdraw` with `If-Match`, an `Idempotency-Key`, `reason` and an optional
  `dryRun`, answering the note at version 1. Withdrawing another user's note answers 403 `note-by-another-user`, a
  withdrawn one 422 `note-withdrawn` (a final state, which a retry cannot change), a `row` the submission's current
  state lacks 422 `validation-failed`.
- **Stored** in `submission_review.note`: id, submission, row, author, time, text, version, and the withdrawal's time
  and reason. A guard trigger refuses any delete and any update other than the author's one withdrawal.
- **Never logged:** a note's text and a withdrawal's reason appear in no log line and no problem, and the idempotency
  record keeps only the request's hash.

**The form dictionary:** `GET /api/v2/forms`; `GET /api/v2/forms/{id}/versions/{number}` (engineering, 2026-12-03).
- **What it gives:** the forms, each with its versions' ids and numbers, in v2's pages ordered by form id; and for
  one version, its sections (`id`, `parent`, `name`, `label`, `repeatable`, `order`), its fields (`id`, `section`,
  `repeatSection`, `name`, `label`, `valueType`, `optionSet`, `mandatory`, `order`) and its option sets with their
  options (`id`, `code`, `name`, `deleted`). Search conditions and view's values use these ids.
- **One dictionary.** The feed's dictionary and this one are the same records from the same builder
  (`FormDictionary`), over the same definitions (`FormDefinitionJdbcReader`): the same derived section ids, the same
  fields left out, the same placements. The builder moves out of the feed's publisher into the normalizer's package;
  the feed writes its records as tables, and the API serves them with the option sets. A test holds the API's records
  equal to `feed.form_field` and `feed.form_section` for every form version.
- **Read from the definitions, not from the feed's tables:** those are written only while the feed is on, up to a
  minute after a form version changes, and carry no options.
- **Who:** any reviewer, of any activity, and an admin. Form definitions are configuration that phones already
  receive; they hold no submitted value.

### 3.3 Delete and restore

- `:delete` marks a live submission deleted, with a reason. It stays with its history, searches leave it out
  unless `showDeleted` is set, and the feed publishes it as deleted. On a deleted submission: 409 `already-deleted`.
- `:restore` makes it live again. On a live submission: 409 `not-deleted`. While one of its rows is live in another
  submission of its lineage: 409 `row-live-elsewhere` (I5).
- The v1 admin delete (`DELETE /api/v1/dataSubmission/{uid}`) records no reason and acts outside the access check.
  It retires once `:delete` is on and the logs show its callers have moved (engineering, 2026-11-25).

### 3.4 Not built, by decision (owner, 2026-11-25)

- **Review status or approval.** Operations do not mark their reviews, and an approval process must not be hardcoded
  unless it is data. If marks are wanted later, they are added as data (engineering, 2026-11-25): defined per
  activity like option sets (code, label, order); applied by `POST …/{id}:mark` with a mark's code and a reason;
  stored in one small table in `submission_review` and shown in history beside revisions; one more permission (for
  example `submissions.mark`); an additive search filter. A mark changes no version, so it causes no conflict and
  stays out of the feed. Nothing else depends on marks, so adding them is additive.
- **Moving rows into an existing submission.** Split covers the need.
- **A feedback workflow** with recipients and states. Feedback is plain notes.

### 3.5 From spreadsheet columns to actions and history

Past campaigns kept their review decisions in spreadsheets, with ad-hoc columns such as `deleted`, `duplicate_1` and
`duplicate_2`, added by different people in different passes (owner, 2026-11-25). Here a `deleted` column is
`:delete` with a reason, undone by `:restore`. A recorded-twice decision is an action, `removeRow` or `:delete` with
that reason; a household served twice stays, with a note. Free text is a note. Columns recording who did what are
history, kept for every change. A value typed over a wrong one is an edit, and history keeps the original. A pass
marking rows as checked is not built (§3.4).

## 4. Move and split

### 4.1 Move

```http
POST /api/v2/submissions/{id}:move
If-Match: "4"
Idempotency-Key: 3c51…
{"reason": "village handed to team T415", "destination": {"assignment": "…a15"}}
```

**Rules.** The destination is an assignment of the same activity that carries the form and is not deleted;
otherwise 422 `destination-other-activity`, `form-not-on-destination` or `destination-deleted`. The current
assignment answers 409 `already-at-destination`, and a deleted submission 409 `already-deleted`.

**Effects, in one transaction**, after the key claim, the submission lock and `If-Match`: the placement columns and
their copied labels are set from the destination, the stored document is untouched, and the version rises by one;
the journal records `UPDATE`, command `MOVE`, with detail `{from, to, entriesOutsidePlacement}`; one outbox row; the
tracking of entries outside placement is updated (§4.3). In the derived tables, the ETL re-projects every value with the new
placement, and the feed carries it: gate A.

**Phones holding the original** (engineering, 2026-11-25). These rules apply only to an uploader with a base version
of their own (§7); everyone else's refusals stay as today.

1. While the uploader has an open conflict, its handling comes first (§7). Otherwise an unchanged re-send, or a copy
   equal to the current state, changes nothing, opens no conflict and is answered `updated`, even where the upload
   checks would refuse it, since nothing is written. Repeated re-sends after a move therefore never reopen a kept
   conflict.
2. Once a `MOVE` revision exists after the uploader's base version, a changed copy that fails authorization is kept
   aside as a conflict (cause `SERVER_SIDE_CHANGE`) and answered `updated`: E4124 (the stored assignment is outside
   the uploader's scope, or the phone moves the submission itself), or E4114 and E4122 (the copy's own assignment was
   handed over).
3. Otherwise a changed copy that passes the upload checks goes on to conflict detection.
4. Without a `MOVE` revision, today's refusals of changed copies stand. A handover made only in configuration, with
   no move, is an existing gap outside this feature.

These rules ship in build step 2, inside the never-fail handling, and take effect only once moves exist.

**Conflicts afterwards.** An open conflict survives a move. Accept never changes placement: it validates the copy,
and creates any new names as entries, against the copy's own assignment; those rows are then tracked as outside
placement.

**Undo:** move it back, with a reason.

### 4.2 Split

```http
POST /api/v2/submissions/{id}:split
If-Match: "0"
Idempotency-Key: 6f1d…
{"reason": "23 households of V9 recorded under V7",
 "rows": ["…k1", "…k2", "…"],
 "destination": {"assignment": "…a9"},
 "topLevel": [{"field": "…d1", "op": "copyValue"},
              {"field": "…p2", "op": "setValue", "value": 23},
              {"field": "…n3", "op": "leaveEmpty"}]}
```

The answer is `201 Created`, with `Location: /api/v2/submissions/{newId}` and `ETag: "0"` for the new submission;
the body names the source's new version.

**Rules.**

- **Rows:** top-level rows of one repeating section only; nested rows travel with their parent. A nested row alone
  answers 422 `row-not-top-level`; taking every row answers 422 `split-takes-all-rows` (that is a move).
- **Top-level values** (engineering, 2026-11-25). Every top-level field holding a value in the source is named once
  in `topLevel`: copied (`copyValue`), set (`setValue`, validated like an edit) or left empty (`leaveEmpty`). A
  field not named answers 422 `top-level-field-unstated`, listing the fields. Nothing is copied implicitly, because
  a copied number adds to reported totals: 29 of the 45 forms with a repeating section hold numeric fields outside
  every repeat. A mandatory field left empty needs `overrideMandatory`. The dry run lists the numeric fields marked
  to be copied.
- **Unmapped top-level values** have no field id, so they cannot be named: they stay in the source, and the dry run
  lists them by path. Unmapped values inside a split row travel with the row.
- **The source** keeps its own top-level values. It must not be deleted.
- **The destination** follows the move's rules. It may be the source's own assignment, to separate two visits
  recorded as one.

**Effects, in one transaction:**

1. the key claim, the source's submission lock, `If-Match`;
2. the new submission: a new id and a server-made uid (the v1 alias, known to no phone); the source's form, pinned
   form version, entered times and creator (its stored `created_by_user_id` and `created_by`, the person who entered
   the rows); the
   destination's placement; exactly the named top-level values, and the selected rows with their ids and nested
   rows; version 0, recorded as `CREATE`, command `SPLIT`, with detail `{splitFrom: {submission, version}, rows,
   topLevel, entriesOutsidePlacement}`; an outbox `SAVE` row;
3. the source: the rows removed and its version raised by one, recorded as `UPDATE`, command `SPLIT`, with detail
   `{splitTo, rows}`; an outbox `UPDATE` row;
4. the tracking of entries outside placement, for both submissions;
5. the idempotency record, naming the new submission; a replay finds the source's version through the journal.

**Derived tables.** With the split re-attribution in production, the new submission's projection moves the split
rows in tall and events, so a split reaches them before the feed (gate A). The feed's publisher writes both
submissions in one feed transaction: the source's records of the split rows show `deleted = true`, and the new
submission's records carry them.

**Phones holding the original.** No phone holds the new submission. The source's phone holds all the rows: an
unchanged re-send matches its base version and changes nothing, and a changed copy is kept aside as a conflict.
Plain accept is refused with 409 `row-live-elsewhere` while the copy holds rows live in another submission of the
lineage; accept and re-apply re-applies the split. A copy whose rows lack ids is detected before any id is minted.
Its rows cannot be matched with the split rows, so both kinds of accept answer 409 `phone-copy-rows-without-ids`
once any row-level server-side change exists after its base version, and keep is the only resolution (engineering,
2026-11-25).

**Undo:** delete the new submission, then `restoreRow` the rows in the source from the revision before the split.
I5 refuses the opposite order, and refuses to restore the new submission while its rows are live in the source.

### 4.3 List entries

- **No change re-homes an entry:** a changed org unit would fail the catalog sync of every phone holding the entry.
  Only accept creates entries, for new names in a phone copy, in the copy's own org unit, as the phone's upload
  would have. E4118 holds in each submission after every change.
- **`entriesOutsidePlacement`** lists the rows whose entry belongs to another org unit than the submission's, in
  answers, dry runs and history. A small table, `submission_review.entry_outside_placement` (submission, row, field,
  entry), tracks them: maintained in the transaction of every move, split and accept that leaves such rows, and
  cleared by the `setEntry`, removal or move back that resolves them. Search does not need it: a condition on an
  entry finds the rows that hold it wherever they are now, through search (§3.1). Whether the table is still needed
  for answers and history is decided with build step 5 (engineering, 2026-12-03).
- **After a move or split,** `setEntry` re-points rows to the destination's entries where they exist. Entries left
  without rows stay on phones, as after today's re-entry workaround; retiring and linking them is the lists
  feature's work.
- **The view marks entries added on a phone** rather than loaded from a list. That helps choose the rows to split:
  households recorded under the wrong village were most likely typed in as new names.

## 5. Invariants, and how they are tested

| # | Invariant | Test |
| --- | --- | --- |
| I1 | One writer: every changed submission gets exactly one revision and one outbox row, in one transaction, both of a split's submissions included | Failure injection after each insert of a split leaves nothing; ArchUnit and the SQL tripwire |
| I2 | No upload item of an uploader with a base version of their own fails because of a server-side change. An open conflict of theirs is handled first: the same copy only counts, any other replaces its copy. Otherwise unchanged re-sends and copies equal to the current state change nothing and open nothing, checked first; changed copies, changed copies refused after a server-side move, and any changed copy of a deleted submission are kept aside. Other uploaders are refused exactly as today | Characterization goldens for each installed phone contract after edit, move, split, delete and restore, copies without row ids included: never a refusal or an unexpected failure. An unchanged re-send after a move, repeated, opens no conflict; a kept conflict stays kept under repeated unchanged re-sends; another user's copy of a submission older than the journal is refused as today and never enters the queue |
| I3 | A move changes placement only, to an assignment of the same activity that carries the form; accept never changes placement | The stored document and row ids compared byte for byte, before and after; refusal tests |
| I4 | Conservation: a split neither loses nor duplicates a row; the new submission holds exactly the named top-level values; unmapped top-level values stay in the source | On a clone, split a random half of every multi-row submission with random top-level choices, then compare rows and top-level totals with the request, through the submission normalizer |
| I5 | A row id is live in at most one submission of a lineage, splits of splits included; `:restore`, `restoreRow` and accept refuse to break it | Lineage checks after every step of the randomized sequences |
| I6 | No change re-homes an entry; only accept creates entries, in the copy's org unit; E4118 holds; the tracking table matches the data | The entry table compared before and after each scenario; the tracking compared with an independent scan |
| I7 | Lineage is recorded both ways | The two split revisions name each other; history shows both |
| I8 | A switched-off method or edit operation is refused whole | 422 `method-not-enabled` and `operation-not-enabled` tests (*`method-not-enabled` is 404 since 2026-12-08, api-v2.md's status rule*) |
| I9 | Once the ETL or the publisher has caught up, each row counts once, under its current submission and placement | ETL tests: a move updates tall and events; a split re-attributes them. A feed test against the journal |
| I10 | A replay returns the first outcome, a split's included | Replay tests, including a reused key with another body |

**Randomized sequence tests** on clone copies interleave edit, move, split, delete, restore, `restoreRow`, keep and
accept with phone re-sends, unchanged and changed, with and without row ids, and check I1–I10 after every step
(engineering, 2026-11-25). Move and split get no spike: their risks are these invariants.

## 6. Concurrency and idempotency

The v2 foundation's rules apply as built ([api-v2.md](../../agent-context/api-v2.md), Concurrency and Changing
Requests). A submission's `ETag` is its version (`"4"`, also shown as `version`; a conflict's is its own, §7), and
`If-Match` is required on every changing method (428 when missing, 412 when stale). Each changing transaction
claims the `Idempotency-Key`, takes the submission lock (`SELECT … FOR NO KEY UPDATE`, the first read), checks `If-Match`,
validates and applies, records the outcome on the key, and commits; a rolled-back attempt takes its claim with it.

This feature adds (engineering, 2026-11-25): the upload routes and the v1 admin delete take the same submission lock
first, and the stored-submission guard, conflict detection and the save read the submission under it. A latch test
proves that no upload item fails when a change commits between two reads.

## 7. Conflicts

Phones send no version and must be answered `updated`; most re-sends are quick retries, and most later ones are
identical. **The base version** of an uploader's copy is the newest revision whose state equals what they last sent:
their `UPLOAD` or `LEGACY_UPLOAD` revisions; a `HELD_RELEASE` on their behalf; a plain `CONFLICT_ACCEPT` of their
copy; or a live baseline, only when the uploader is the submission's creator: its stored creator, compared as
`StoredSubmissionGuard` compares it, by user id (`created_by_user_id`), and by the `created_by` login only where the
submission has no creator id (engineering, 2026-11-25; by id since 2026-12-01). Any other uploader has no base version of their own:
they never uploaded the submission, and it is older than the journal or someone else made it.

**First,** a copy is tagged if any of its rows lacks an id, before any id is minted, on both upload routes.

**The decision,** for each upload item of an existing submission, under the submission lock, in this order
(engineering, 2026-11-25):

- **While the uploader has an open conflict on the submission,** its handling comes first, before the steps below
  and before any save (*A re-send while the conflict is `OPEN`*).
- **For an uploader with a base version of their own:**
  1. A copy equal to the base version's state, or to the uploader's last decided conflict copy, is an unchanged
     re-send: it changes nothing and opens nothing, so a kept conflict stays kept.
  2. A copy equal to the current state changes nothing and opens nothing.
  3. After a server-side `MOVE` later than the base version, a changed copy that fails authorization (E4124, E4114,
     E4122) is kept aside as a conflict. Any other refusal stays a refusal.
  4. A server-side change after the base version keeps the copy aside as a conflict. Server-side changes are `EDIT`,
     `MOVE`, `SPLIT`, `DELETE`, `RESTORE`, another uploader's accept, `ADMIN_DELETE`, and a deleted baseline, which
     counts for every uploader, also as the submission's first revision: a submission deleted before the journal
     began (engineering, 2026-11-25). Another uploader's plain upload, an admin's v1 re-send included, is not one.
     Each counts only if it changed the compared state, the revision's against the one before it: one that changed
     only labels or technical columns leaves nothing for a copy to conflict with (journal-guards re-check,
     2026-12-06). A deleted first baseline has no revision before it and always counts.
     The conflict's cause is `SERVER_SIDE_CHANGE`, also when step 3 keeps a refused copy aside.
  5. Otherwise the upload applies as today.

  Steps 1 and 2 come before the upload checks. Nothing is written, so a copy the checks would refuse after a move is
  still answered `updated`.
- **For any other uploader,** the upload checks run first, exactly as today, and their refusals stay refusals, so
  these copies never enter the conflict queue. An authorized copy equal to the current state, or to their last
  decided conflict copy, changes nothing (engineering, 2026-11-25). Otherwise it takes the submission's first revision
  as its base, so any server-side change since then keeps it aside; without one it applies as today.

**Reference refusals come first** (engineering, 2026-11-25): before a copy is kept aside, the upload's Reference checks
run against the copy's own assignment, and their refusals stay refusals, as today: E4118 (an entry twice in a field)
and E4119 (an entry of another org unit). A copy kept aside creates no entries until it is accepted.

**A changed copy of a deleted submission** is kept aside whatever the base version (engineering, 2026-11-26): under
6.5.6 a re-send onto an already deleted submission wrote an `UPLOAD` revision onto it, which gives the phone a base
that hides the delete. An unchanged copy still changes nothing, and an open conflict still comes first. Phones send
`deleted` false, so a copy differs from a deleted base's state and is kept aside, once per uploader, then counted.
With no server-side change after its base, its cause is `SUBMISSION_DELETED` (*The cause and the base version*,
below).

**The comparison is structural** (engineering, 2026-11-25): two documents without row metadata, together with their
deleted flag, assignment and status. A copy is unchanged only if applying it would write nothing the client owns
differently. It does not go through the submission normalizer.

- **Row metadata** is exactly the normalizer's row structure keys: `_id`, `_index`, `_parentId` and
  `_submissionUid`, ignored. Everything else compares, the top-level `_status` included, which only phones write.
  Build step 2's measurement (every live submission re-sent unchanged gives 0 conflicts) checks that phones do not
  change `_status` between re-sends; if they do, it joins the ignored keys on that evidence.
- **The status counts:** `data_submission.status`, which an upload writes from the copy; phones never send it, API
  callers can.
- **The form version does not count** (engineering, 2026-11-26): an update never writes it (`template_version_uid` is
  set at creation and kept, golden W1-07), so a copy that differs only in its form version, with identical data,
  changes nothing.
- **The deleted flag counts:** a `deleted: true` copy against a live state is a change (golden W1-14).

**It never fails an upload item:** an exception in detection keeps the copy aside with cause `DETECTION_ERROR`.
Only a failure to store the conflict can fail the upload item.

**The cause and the base version** (engineering, 2026-11-27 and 2026-11-30) are facts about different copies:

- **The cause** says why a copy was kept aside, found when it was kept: the copy that opened the conflict, or a later
  copy kept aside for a reason of its own, which records its cause in its place. A later copy that only the open
  conflict keeps aside leaves the cause as it was, so the cause need not be about the copy held now.
  - `SERVER_SIDE_CHANGE`: a server-side change came after that copy's base (step 4, a move's refused copy and a
    deleted baseline included), even when the submission is also deleted now;
  - `SUBMISSION_DELETED`: the submission is deleted now, and no server-side change came after that copy's base;
  - `DETECTION_ERROR`: detection failed.
- **`base_version`** is the base of the newest copy the conflict holds, which the three-way view needs. A copy whose
  base detection could not find leaves the one known.

The conflict view never reads the cause and `base_version` as a pair.

**Storage:** `submission_review.conflict` holds one open conflict per submission and uploader; its state (`OPEN`,
`KEPT`, `ACCEPTED`) and its cause; the base version and whether the copy's rows lack ids; the copy, the upload item as
its route parsed it (the fidelity of an upload today, not the raw bytes); its first and last receipt times, a re-send
count and the conflict's own version; and the decision. The held-upload table
is not reused: it allows one row per uid and treats released rows as final.
*Superseded for storage (the journal's design note, reviewed 2026-12-07; [the journal's
shape](../submissions/README.md#the-journals-shape)):* a phone copy kept aside is a lifecycle fact like a hold, so at
the lifecycle move each copy becomes a `PHONE_COPY` item in the submission's stream, a keep a `KEEP` item, and an
accept the accepted revision itself, with `decides` naming the copy. Every copy is kept, its cause and base version on
the copy; the conflict's state and its `ETag` version are derived from the items; the re-send count is dropped. Until
then this table is the conflicts' store. Build step 4 writes keep and accept against items.

**A re-send while the conflict is `OPEN`** (engineering, 2026-11-25): its handling runs first, before the decision's
steps and before any save, so the open conflict always holds the uploader's newest copy: an uploader with an open
conflict never writes the submission directly, and an accept never applies a copy the phone abandoned. A copy equal
to the conflict's copy changes only its re-send count and last receipt time. Any other copy, one equal to the base
version's state or to the current state included, replaces the conflict's copy once the upload checks pass, counts as
a re-send, keeps the first receipt time and raises the conflict's own version, which changes its `ETag`: a decision
made on the old view answers 412 `precondition-failed`. A copy that step 3 keeps aside after an access refusal
replaces it too, like any copy kept aside; a copy refused outright, a Reference refusal included, never does.

**Resolution** (read and decided by the activity's reviewers, unless build step 4 gives changing a role of its own,
§8):

- **The view** shows three columns, the base version, the current state and the phone copy, with each value and row
  marked as changed on the phone, on the server, or both. Its base column is the state at `base_version`.
- **The conflict is a versioned resource** (engineering, 2026-11-25). Its strong `ETag`, opaque to clients, covers
  what the conflict view shows: it changes when the phone copy changes (the conflict's own version) or when the
  submission's version does. `:keep` and `:accept` send `If-Match` with that `ETag`; a stale tag answers 412
  `precondition-failed`, and the resolver views the conflict again. So every decision is made on the three-way view
  the resolver actually saw. The representation has no `version` member, since R9 keeps `version` for the
  submission; the items of `GET /api/v2/conflicts` carry each conflict's `ETag` as `etag`.
- **Keep** closes the conflict with a reason. The submission is unchanged, and no revision is written.
- **Accept** makes the copy's values and rows the state, by the resolver on behalf of the uploader. Placement never
  changes; validation and new entries use the copy's own assignment. It is also refused with 409
  `row-live-elsewhere` while the copy holds rows live elsewhere in the lineage, and with 409 `already-deleted` on a
  deleted submission.
- **Accept and re-apply** (`reapplyEdits`) also replays, in order and in the same revision, the edit operations of
  the server-side edits since the base version, with splits replayed as row removals.
- **A copy whose rows lack ids:** both kinds of accept answer 409 `phone-copy-rows-without-ids` once any row-level
  server-side change exists after its base version (an operation addressed to a row, a removal, a restore or a
  split). Keep is the only resolution.

## 8. Access: who may review

*Superseded 2026-12-08, kept as history (owner, N69: "a reviewer is just an editor, with edits access rights for
something already there"; the design sweep's decision 2): role lines and `REVIEWER` are not built as designed here.
The code checks capabilities, users get grants of capabilities in a scope, and any role is a named bundle defined as
data, designed in the access design note (N69). The check's admin flag (below) is a role in an interface, replaced
there with capabilities (N70).*

Who may search, view and, later, change an activity's submissions is access. Access belongs to DataRun's access
model: on the server, authoritative, and apart from anything a phone shows (owner, 2026-11-30, N49); it derives from
lines by ids (owner, 2026-12-01, decision B). Submission review builds the model's first slice, role lines.
Its words are in [access scope's glossary](../access-scope/CONTEXT.md). Until access scope has a specification of
its own, this section is the slice's design; it moves there then, and this section keeps only what review asks of it.

**The starting point** (owner, 2026-12-03, N52): one reviewer line per activity, by ids. Reviewers limited to an
area come later, on decision B's lines, and the design leaves room for them (below).

**A role line** gives one user one role in one activity: `user` (`app_user.id`), `role`, `activity` (`activity.id`).
One role exists, `REVIEWER`. A line is current from when the admin writes it until it is ended, and gives access to
the activity's submissions of any time.

**No validity dates** (owner, 2026-12-03, N54: "time for access is not required, we have activities that aren't
bounded by time and so is the roles reviewing"). Writing a line and ending it are recorded history, each with who,
when and why; they are not scheduling, so a line has no `validFrom` or `validTo` and cannot be written for the
future. An ended line stays ended; giving the role again writes a new line. A time-bounded line, if ever needed, would
be one more optional scope predicate in the access check, with no change to the API.

**Amended 2026-12-07** (owner, N62: "access would certainly needs to expire by itself if configured to end by itself,
and the admin wants it"). A line may carry an optional end time; access then stops by itself at the first request
after it, evaluated at request time, and "current" means not ended and not past its end time. Without one, the
paragraph above holds. This replaces its last sentence: the end time is part of the line. Its words (end time,
expired) are in [access scope's glossary](../access-scope/CONTEXT.md); its storage and API change with its build.

**What a reviewer may do** in the activity they review (owner, 2026-12-03; engineering):

| Action | Where |
| --- | --- |
| Search the activity's submissions, deleted ones on request | §3.1 |
| View one, read its history | §3.2 |
| Read the form dictionary of any form | §3.2 |
| Read the activity's notes, write notes, withdraw their own | §3.2 |
| Change submissions: edit, move, split, delete, restore, decide conflicts | The owner's question at build step 4. Engineering recommends the reviewer role, since correcting includes finding (N9) |

Notes need no separate right: writing them is part of the reviewer role (engineering default, 2026-12-03, not
objected to by the owner).

**The access check** (engineering, 2026-12-03). One service decides, and every v2 route that touches an activity's
submissions asks it; no route decides on its own.
- It takes the caller's user id and whether they are an admin (*the admin flag superseded 2026-12-08, N70: the
  interface takes the user id only*), the action, the activity and the place the request concerns, and reads the
  caller's current role lines, those not ended. The web layer reads the first two from `ApiCaller`; the check itself
  depends on no web type. The place is unused until area-limited lines exist.
- It caches nothing, so a line ended takes effect at the next request, as v2 already reads the account's authority
  from the database on every request ([api-v2.md, Authentication](../../agent-context/api-v2.md#authentication)).
- For one submission (view, history, notes), the activity is the submission's own, from its stored placement. An
  unknown id answers 404 `not-found`; a known one outside the caller's lines answers 403 `forbidden`.
- For a search, the check gives the caller's scope: the activities their current lines cover, and later the places.
  The search intersects its filters with it (§3.1), so a filter outside it matches nothing and a caller with no line
  gets an empty page, without a 403. Once lines can be limited to places, the search narrows by them without a second
  decision.
- A submission whose stored activity names no activity has no reviewers: no one can view it through v2.

**Admins** (engineering, 2026-11-25, kept). An admin, an account with `ROLE_ADMIN`, writes and ends role lines.
`ROLE_ADMIN` gives no reviewer right: an admin who reviews holds a role line like anyone else, so that every change
and note names a person who held a role in that activity.

**Team form grants stay separate.** Role lines never reach phones, and a team form grant (`EDIT_SUBMISSIONS`,
`APPROVE_SUBMISSIONS`, …) gives no reviewer right.

**Storage** (engineering, 2026-12-03): `access.role_line`, in a schema of the access model's own, not this feature's.

| Column | Meaning |
| --- | --- |
| `id` | The line's id, a new ULID text (`CodeGenerator.nextUlid`), as the conflict table's |
| `user_id`, `role`, `activity_id` | Who, which role, where: keys to `app_user` and `activity` |
| `version` | 0 when written, 1 once ended; the `ETag` |
| `created_by_user_id`, `created_at`, `reason` | The admin who wrote it, when (the transaction's time) and why |
| `ended_by_user_id`, `ended_at`, `end_reason` | Who ended it, when and why; null while it is current |

- **One current line** per user, role and activity: a partial unique index on (`user_id`, `role`, `activity_id`)
  where `ended_at` is null. Ending a line therefore always ends that access. When area lines arrive, the index gains
  the line's scope, so that one user may review two areas of one activity at once.
- **History is never rewritten:** a guard trigger refuses any delete, and any update other than the one end, which
  sets the end's columns and the version once, at the transaction's time.
- **Rollback** of the changeset refuses once a line exists: lines are the record of who could review what, and since
  when.

**The API** (engineering, 2026-12-03), every route complete in the OpenAPI document:

| Route | Who | Answer |
| --- | --- | --- |
| `GET /api/v2/role-lines` | An admin: every line, filtered by `user`, `activity`, `role`, `current`; anyone else: their own lines only (another `user` answers 403) | A page of lines, newest first |
| `GET /api/v2/role-lines/{id}` | An admin, or the line's user | The line, with `ETag` |
| `POST /api/v2/role-lines` | An admin; `Idempotency-Key` (a create, [api-v2.md](../../agent-context/api-v2.md#changing-requests)); `{user, role, activity, reason}` | 201 with `Location` and `ETag: "0"`; 409 `role-line-already-current`, naming the current line; 422 `validation-failed` for an unknown user or activity |
| `POST /api/v2/role-lines/{id}:end` | An admin; `If-Match`, `Idempotency-Key`, `reason` and an optional `dryRun` | The line at version 1, ended now; 422 `role-line-ended` when it is already ended, a final state |

A line's representation names the user and the activity as `{id, name}` and `{id, code, name}`, never a login.
Activation: the switch `role-lines` (§12), which may go on before gate A so that the admin writes the reviewer lines
in advance; nothing reads them until review's own switches are on.

**Room for area-limited reviewers** (owner, 2026-12-03; decision B). A role line will be able to carry one of decision
B's lines: an area line, which follows the place map, or a village line or a named list, which stays as written.
- The table gains a nullable reference to that line, and the access check derives the places it allows.
- Callers do not change: the check already takes the place, and the search already takes its access filter from the
  check.
- Which map judges a submission, the current one or the one at capture, is designed with that slice, on the dated
  place map.
- A move or split then needs the reviewer to cover both placements.

**No approval workflow** (owner, 2026-11-25). Marks, if ever wanted, add one action to a role (§3.4).

**Everything stored names users by id,** never by login.

## 9. API conventions

The v2 conventions apply as built ([api-v2.md](../../agent-context/api-v2.md)). This feature's naming rules come
from a study of operations' words, field data platforms and API design guides (engineering, 2026-11-25):

- **R1. Nouns come from the glossary.** Collections are plural, path segments kebab-case, JSON members and query
  parameters camelCase. Resources: `submissions`; `submissions/{id}/revisions/{version}`;
  `submissions/{id}/notes/{noteId}`; `submissions/{id}/conflicts/{conflictId}`; `conflicts` (the open conflicts
  across submissions); `forms/{id}/versions/{number}`; `role-lines` (the access model's, [its
  glossary](../access-scope/CONTEXT.md)).
- **R2. Standard methods where they fit.** List and get read; create makes notes and role lines. Nothing is deleted
  through the API: a note is withdrawn and a role line ended, each by a named method, and both stay recorded.
  Submissions get no PUT and no PATCH: every change is a named method with its own validation, access check, switch
  and journal command. Rejected: JSON Patch on the representation (it cannot
  express a split, and leaves intent to be inferred from paths) and a full replace (history must diff, and dropped
  fields are deleted). A JSON Patch media type can be added to `:edit` later.
- **R3. Custom methods carry intent:** `POST /api/v2/{resource}:{verb}`, verbs from the glossary in camelCase, with
  no prepositions. Submissions: `:edit`, `:move`, `:split`, `:delete`, `:restore`. Conflicts: `:keep`, `:accept`.
  `submissions:search` is a safe read sent as a POST because its filter body is large. Each changing method is one
  permission check, one switch (plus one per edit operation inside `:edit`) and one journal command of the same
  name: `EDIT`, `MOVE`, `SPLIT`, `DELETE`, `RESTORE`, `CONFLICT_ACCEPT`. Keep writes no revision. A note is
  withdrawn with `:withdraw` and a role line ended with `:end`; neither touches a submission. `:delete` is the
  one deliberate reuse of a standard verb: it needs a required reason in a body, and content in a DELETE request has
  no defined meaning (RFC 9110). The colon keeps actions apart from sub-collections; ids never contain one.
- **R4. Every changing method takes the same four things:** `If-Match`, an `Idempotency-Key` (a UUID), a required
  `reason`, and an optional `dryRun`; `:withdraw` and `:end` included. A create takes an `Idempotency-Key` and no
  `If-Match`; a role line's create also takes a `reason`, since writing it is recorded history.
- **R5. An edit's list is `operations`, and each item has an `op`** (JSON Patch's names): a camelCase verb and noun.
  Operations apply in order, all or none, against the `If-Match` version. `op`, not `type`, because `type` is the
  problem type in errors that point into the same body.
- **R6. Nothing is meant by null or by omission.** Clearing is `clearValue`, never `setValue` with null. Whatever a
  request leaves out is untouched.
- **R7. Targets by id only:** `field`, `row`, `entry`, `assignment`, `submission`; never names, section paths or
  array indexes. Move and split name their target `destination`. Responses expand references as `{id, code, name}`.
- **R8. No write masks; reads use `fields`** to limit which fields' values come back (search, §3.1).
- **R9. One name per state, and never a bare `status`.** States: `deleted` (a boolean, as in the table, the journal
  and the feed) and `hasOpenConflict`. `version` is the submission's revision number and `formVersion` the form's;
  the API's own version appears only in the path. Times: `created…` for when the server stored the submission,
  `entered…` for the phone's times. `place` filters one place, `area` a place and everything under it; `creator` is a
  user id.
- **R10. Spelling follows the word's role:** enumeration values UPPER_SNAKE; verbs and ops camelCase; problem codes
  kebab-case.
- **R11. Errors are RFC 9457 problems with a `code` from one registry.** A code names the problem, not the remedy.
  Values and reasons are never repeated in an error. A 409 never carries the bare code `conflict`, so that it cannot
  be mistaken for a submission's conflict. Published codes are contract.
- **R12. `reason` is only ever a person's text;** codes the server assigns are `cause`.
- **R13. Paging** is `limit` and `cursor`, answered with `{items, next}` and `Link: rel="next"`, without totals.
  `:search` takes them as query parameters too, its filters in the body, and sends no `Link`: the next page is the same
  POST with the cursor and the same body. A cursor holds the list and the position only, so a cursor in a logged URL
  reveals nothing of the filters.
- **R14. Batches, if the tools need them,** are `:batchEdit`, `:batchMove` and so on, all or none like single
  requests. v2 never says "bulk".
- **R15. Long-running work is a job,** never an operation.

**Problem codes this feature adds** (engineering, 2026-11-25):

| Area | Codes |
| --- | --- |
| Search | `search-timeout`, `search-unavailable` (503) |
| Notes | `note-by-another-user` (403); `note-withdrawn` (422; *409 since 2026-12-08, api-v2.md's status rule*) |
| Role lines | `role-line-already-current` (409); `role-line-ended` (422). *Superseded 2026-12-08 with role lines (N69)* |
| Validation (422) | `mandatory-field-empty`; `not-an-integer` and the other value-type codes; `not-an-option-code`; `field-not-in-form-version` |
| Entries (422) | `entry-outside-placement` (`setEntry`); `entry-already-in-submission` (`setEntry`, `restoreRow`) |
| Rows | `row-not-top-level`, `split-takes-all-rows`, `top-level-field-unstated` (422); `row-live-elsewhere` (409) |
| Destinations | `destination-other-activity`, `form-not-on-destination`, `destination-deleted` (422); `already-at-destination` (409) |
| State (409) | `already-deleted` (delete, move, split or accept on a deleted submission); `not-deleted` (restore) |
| Phone copies (409) | `phone-copy-rows-without-ids` |

Every code in this table is new to the registry (`ProblemCode`). Already there: the switches' codes,
`method-not-enabled` and `operation-not-enabled`, and `forbidden`, `not-found`, `validation-failed` and
`payload-too-large`. A refused search condition is a `validation-failed` finding pointing at it (`#/where/2/op`), with
no value repeated.

**409 or 422** (engineering, 2026-12-03, following [api-v2.md](../../agent-context/api-v2.md#errors)): 409 when the
same request may succeed later, as a role line for a user who holds a current one may once that one is ended; 422 for
a final state that no retry changes, as a withdrawn note or an ended role line. *Superseded 2026-12-08 (the design
sweep's decision 5) by the one [status rule in api-v2.md](../../agent-context/api-v2.md#errors), from RFC 9110 and RFC
9457. By it `note-withdrawn` is 409; each step's design note checks its own codes against it.*

**The published contract** (engineering, 2026-12-03). The admin learns the API from its OpenAPI document, so every
route of build step 3 is complete there before it merges: each parameter and member described, with its type,
limits and nullability; every enumeration, open where responses may add values; each operation's own answers listed
with their problem codes (403, 404, 409, 412, 422, 428, 503) beside the default problem; request examples with invented
ids; the `ETag` header on every versioned answer. The snapshot (`docs/api/openapi-v2.json`) changes in the same
commit as the route.

## 10. The journal and the feed

*Superseded in part, 2026-12-07 (N63): the journal becomes the only truth and the write appends first (R1), so "one
writer: the submission, its revision and its outbox row" holds until R1; changes come after step C, in the canonical
format, so the write direction back to stored places is not built; search reads heads, not the feed, which is parked.
The current statements: [submissions](../submissions/README.md).*

| Piece | From the journal | From the submission normalizer, the ETL and the feed |
| --- | --- | --- |
| View, `ETag` | The version equals the head's | The state by field id and row id, typed |
| History | Revisions: kind, command, actor, on behalf of, reason, time; split lineage in `detail` | Differences between consecutive states |
| Changes | One writer: the submission, its revision and its outbox row in one transaction (two of each for a split) | The write direction: from field id and row id to the stored place |
| Conflicts | Base versions, server-side changes, the operations to re-apply | None: the comparison is structural |
| Search | — | The feed's tables: the normalizer's values, references as ids, rows as records (§3.1) |
| Derived tables | Each change is revisions and outbox rows | The ETL's split re-attribution now; the feed later |

**The journal grows additively** in this feature's changesets (engineering, 2026-11-25). *(The columns and
changesets named in this paragraph are today's; the journal's shape, and with it what these commands record, is its
design note's: [the journal's shape](../submissions/README.md#the-journals-shape).)* Build step 2's adds the
commands `EDIT`, `MOVE`, `SPLIT`, `DELETE`, `RESTORE` and `CONFLICT_ACCEPT` (the v1 admin delete keeps
`ADMIN_DELETE` until it retires) and allows `on_behalf_of_user_id` for `CONFLICT_ACCEPT`, so conflict detection
recognises them before anything writes them. Step 4's adds the kind `RESTORE`; `reason` required for those commands;
a nullable `detail jsonb` holding the edit operations, top-level choices, overrides, `formRules: NOT_RUN`, lineage,
`entriesOutsidePlacement` and the conflict id. Each re-creates the checks it changes, and its rollback refuses once
such revisions exist.

**The submission normalizer** (`SubmissionNormalizer.normalize`, on `develop`) turns a stored submission into values
keyed by row id and field id, typed by its form version. It never fails on data: it flags what it meets (normalization
flags) and counts them per submission. Search, view, history and the feed's publisher read through it; edits also need
the write direction, from field id and row id back to the stored place.

**The feed** ([submission feed](../submission-feed/README.md)) publishes each submission's current state.
It is DataRun's own current-state read model for its reporting (owner, 2026-12-01). It carries the creator by user
id (owner, 2026-11-26, N36) and no editor, reason or command; history stays in the journal. A split's two
submissions are published in one feed transaction. A deleted submission's record shows `deleted = true`, and its
rows stay as they are; a removed row and a row split away show `deleted = true`. A row's `deleted` means only that the
row is not in its submission's current state: a change the feed makes before its first publication (§12, step 3's
prerequisites), since readers already join `NOT s.deleted`.

**This feature's tables** live in schema `submission_review`: conflicts with their phone copies, notes, and, with
build step 5, entry tracking. Role lines belong to the access model, in schema `access` (§8). Both are internal:
DataRun publishes data only through the feed (owner, 2026-12-01).

## 11. Effects

- **Phones.** No route, DTO or response shape changes; what the server does with some copies changes, and the answer
  stays `updated`. New goldens per phone contract cover copies after each server-side action, copies refused after a
  move, copies without row ids, detection errors, and held and practice uploads (unaffected).
- **Derived tables.** The load is small: about 800 changes a day, against the ETL's capacity of about 40,000 an hour.
- **The feed.** *(Superseded 2026-12-07: the feed is parked and search reads heads, N63.)* Search reads it (§3.1), so it
  gains a second reader inside DataRun beside reporting, and its tables gain search indexes that its publisher
  maintains; their cost is measured in step 3. Before its first publication it changes twice, each in its own commit
  (§12): a row's `deleted` means only "not in the current state", and `freshness` gains a complete-through time. Its
  evolution rules then protect search as they protect reporting.
- **Privacy.** Logs carry ids, versions, commands and counts only; problems never repeat a value or a reason.
- **v1.** The v1 admin delete retires as its own step (§12). `/objects` keeps its answer to old apps until they
  retire. *(Superseded 2026-12-06, owner N61: the v1 submission reads retire, and `/objects` answers an empty page to
  everyone, step 2 of the [approved sequence](../submissions/README.md#the-sequence); not yet built.)*

## 12. Build order and activation

*Superseded 2026-12-07 as the build order (N63): the order is the [approved
sequence](../submissions/README.md#the-sequence). Reading (role lines with their optional end, view, history, notes)
comes after R1; search after step C; build steps 4 and 5 after step C. Step 1's write direction is not built. Step 3's
prerequisites 3a and 3b change the parked feed and are not planned; 3c and 3d are checked again in the reading step's
design note. Search's switch no longer depends on the feed's. Step 6 measures search on canonical heads. Gate A's search
condition and gate B's condition are decided again in their steps' design notes, under the rule that the old analytics
never shape the core (N63). The tables below are history.* *Revised 2026-12-08 (engineering, the design sweep's
decision 1): reading comes after step C, beside search, not after R1.*

There is no delivery deadline, and no search-only release: searching is of no use without acting on the results
(owner, 2026-11-25). Each step ends reviewed and rehearsed, and users get one coherent capability.

| Step | Contents | Proves |
| --- | --- | --- |
| 0 | The revision journal in production (6.5.6); the v2 foundation on `develop` | — |
| 1 | The submission normalizer (reading by row id and field id, typed values: on `develop`) and the write direction back to stored places | Agreement with the feed spike on every submission |
| 2 | Its own release, reviewed: the submission lock first on the upload paths; conflict detection shipped switched off, with the tagging of copies without row ids and the never-fail handling of copies refused after a move; the journal changeset of submission review's commands, so detection recognises them; the ETL's split re-attribution (shipped in step 2's first phase, `3c65b55f`) | Goldens unchanged with the switch off. With it on, on a clone: unchanged re-sends of live submissions, with and without row ids, give 0 conflicts and 0 failures for every holder; copies to deleted submissions, those deleted before the journal began included, are counted separately (one equal to its holder's base version's state changes nothing; any other is kept aside, once per uploader, then counted); changed copies after seeded server-side changes are all kept aside. ETL test: split rows re-attributed |
| 3 | First its prerequisites, each its own commit (below). Then role lines and the access check (§8); search on the feed's tables, with its indexes, the scope, the timeout, row conditions and `asOf` (§3.1); view, history, notes, and the form dictionary built with the feed's (§3.2); their switches | The prerequisites' own tests. The clone measurements below, recorded before the merge. Refusals: no line, an ended line, another activity, another author's note; a search outside the caller's scope answers an empty page. Search equal to the reference evaluator over published states; a deleted submission's rows; the dictionary equal to the feed's; view equal to the feed's record of the same version. The publisher's and the ETL's cost with the indexes. Goldens unchanged with every switch off and on. Every route complete in the OpenAPI document |
| 4 | Edits; delete and restore with lineage checks; the conflict view, keep, accept, accept and re-apply; validation; dry run; the journal's second changeset (the kind `RESTORE`, required reasons, `detail`). The conflict view takes its base from `base_version` and never reads the cause and `base_version` as a pair (§7) | I1, I2, I5, I8, I10; 428, 412, 422 and replays; integrity check 11 reads 0 |
| 5 | Move and split: destination rules, top-level choices, entry tracking, the two-submission transaction, lineage, accept's split rules; the randomized sequences | I2–I7 and I9 on the clone; rows and top-level values conserved |
| 6 | The scaled measurement on the feed's tables: about 30,000 village-shaped submissions of about 70 rows, and about a million submissions without rows | p50 and p95, warm and cold, for step 3's search shapes against its p95 target; the statement timeout; the publisher's and the ETL's cost with the search indexes at that size |
| 7 | After activation: the v1 admin delete retired | Logs show no callers; goldens adjusted with intent |

**Activation in production,** each gate on the owner's go:

| Gate | Turns on | When |
| --- | --- | --- |
| First | Conflict detection | Before any change; users see nothing new |
| A | Search, view, history, notes; `setValue`, `setEntry`, `restoreRow`, move, split, delete, restore, conflict decisions | With the capability; split once the split re-attribution is in production; search once the feed is on, its first publication complete (it has a complete-through time) and integrity check 12's publication lines at 0 |
| B | `clearValue`, `removeRow` | When DataRun's own derived data handles a removed or cleared value: the feed does; tall and events either apply removals in their loader or are retired first. DataRun decides it, as its own release management |
| Then | The v1 admin delete retired | Once `:delete` is on and the logs show its callers have moved |

Gate B is server-wide (engineering, 2026-11-25; revised 2026-12-01). No gate waits on an outside party: activation is
DataRun's own release management, decided by DataRun's readiness (owner, 2026-12-01).

**Step 3's prerequisites** (engineering, 2026-12-03, from the design review), each its own commit and reviewed, ahead
of step 3 proper. The first two change the feed before its first publication, when its contract may still change
(owner, 2026-11-26, N37); each changes the contract, the code and integrity check 12 together.

| # | Change | Why |
| --- | --- | --- |
| 3a | **A row's `deleted` means only "not in its submission's current state."** The publisher stops copying a submission's deletion into its rows, so a delete or a restore rewrites the submission's record only. Contract §9 and check 12 follow: 12d (live rows of a deleted submission) goes, and 12f counts deleted submissions' rows too | Readers already join `NOT s.deleted` (contract §8, §13). Search then matches a deleted submission's rows as view shows them, without reading the publisher's internals |
| 3b | **A complete-through time in `feed.freshness`:** set only when the publisher measures, meaning every change recorded up to it is published, the backlog, pending changes and reconcile considered; null until the first publication completes | Search's `asOf`, read in the same snapshot as its results; DataRun's reports can show it as "data as of" |
| 3c | **One published-state builder** in `submission.normalized`: from a stored state to the published values (the normalizer, references as ids, unmapped and unresolved values, the username marker), taken out of the feed's writer and used by it, view, history and a revision's detail | View equals the feed by construction, and the username marker applies everywhere |
| 3d | **Cursors without a query binding:** a cursor holds a format version, the list's name and the keyset position; the client sends the same filters with each page, and every request applies scope and filters. `QueryBinding` and its key setting go; `api-v2.md`'s Paging follows (phase 0 review, 2026-12-05, replacing the HMAC binding first built) | Search's cursor travels in a URL. A binding's only use was to notice filters changed mid-paging, which then only start the new query's pages at that position; it cost a digest of filter values inside the token, a key, restart invalidation and a caller binding |

**Step 3's switches** (engineering, 2026-12-03; three, after the design review), each an `ActivationSwitch`, off by
default, with a `DATARUN_ACTIVATION_…` variable in both compose files and `.env.example`:

| Switch | Turns on | Requires |
| --- | --- | --- |
| `role-lines` | The role-line routes | — |
| `submission-view` | View, history, the form dictionary, notes | `role-lines` |
| `submission-search` | Search | `role-lines`, `submission-feed` |

- A switched-off route exists in the OpenAPI document and answers 422 `method-not-enabled` (*404 since 2026-12-08,
  api-v2.md's status rule*)
  ([api-v2.md, Activation Switches](../../agent-context/api-v2.md#activation-switches)).
- `role-lines` may go on before gate A, so that the admin writes reviewer lines ahead of it. The other two go on with
  gate A.
- Switching the feed off turns search off with it; view, history and notes stay.
- Rollback is the switch: role lines and notes stay stored, and their changesets refuse to roll back once a row
  exists.

**What step 3 measures on a production clone** (engineering, 2026-12-03), read-only, with the feed's first publication
run on that clone; the record keeps plans and counts only:
1. the feed's first publication there, if not already measured by the feed's own rehearsal;
2. each search index's size and build time; with and without them, the publisher's WAL per change, HOT share and time
   per change, and the ETL's throughput, since the feed writes in the ETL's transaction;
3. `EXPLAIN (ANALYZE, BUFFERS)`, p50 and p95, warm and cold, against the target of p95 under 1 s for common shapes:
   - `{}` for a reviewer of the largest activity, and for a reviewer of every activity;
   - the largest area;
   - each filter alone and in pairs;
   - a range on a common row field;
   - a rare equality across forms, and an equality on a common option and on a list entry;
   - an unfiltered text `contains`;
   - row conditions in one section and in nested sections;
   - `showDeleted` with a row condition;

   with `work_mem` 8MB and no spill. A shape that misses the target names the index or physical change that would
   meet it, which is then built and measured again;
4. the statement timeout's setting, from 3;
5. counts that shape the rules: submissions whose activity names nothing; fields whose values sit in different
   containers across versions, or in several forms with different types; values that do not parse as their type, by
   type; the stored forms of date and date-time values; the most revisions on one submission;
6. view and history: time to read and build the published state of the largest submission, and its longest history.

**The operations screen, with its browser login, follows the API.** The owner decided on 2026-11-25: the API first,
used by the administrator's tools, then the screen. On 2026-11-27 he added that the campaign needs the screen.
- Its design starts beside step 3.
- Its build starts once step 3's read API is merged.
- It uses only the v2 API.

**Later, by need:** marks as data; `addRow`; creating a submission through the API; reviewers limited to an area,
on decision B's lines (§8); search filters by assignment, entered times, open conflict and value issues.

## 13. Example, end to end

Invented ids and values. Team T312 has assignment A7 in village V7 and assignment A9 in village V9. Submission S
(`…7f3a`) was sent for A7 with 64 rows; 23 of them are households of V9.

1. **Search.** `POST /api/v2/submissions:search` with `{"activity": "…c4", "form": "…a1", "team": "…t3", "place":
   "…v7"}` returns S at version 0.
2. **View.** `GET /api/v2/submissions/…7f3a` answers with `ETag: "0"`.
3. **Split.** The request of §4.2, with the 23 rows and the destination A9. The answer is `201 Created` with
   `Location: /api/v2/submissions/…9c2e`. S is at version 1 with 41 rows; the new submission is at version 0 with
   the 23 rows, split from S.
4. **History of S** shows "Split by ‹user› · 4 Dec 10:12 · 23 households of V9 recorded under V7 · 23 rows to
   …9c2e (V9)". In the journal this is S's revision 1, kind `UPDATE`, and the new submission's revision 0, kind
   `CREATE`, both with command `SPLIT`.
5. *(Superseded 2026-12-07: the feed is parked.)* **The feed** publishes, in one feed transaction, S at version 1, its
   23 row records now `deleted = true`, and the new submission at version 0 with the 23 rows; each keeps its creator,
   and neither carries a command or an editor. Once the derived tables and the feed carry them, V9 no longer shows as
   uncovered.
6. **An edit.**
   ```http
   POST /api/v2/submissions/…7f3a:edit
   If-Match: "1"
   Idempotency-Key: 9b4e…
   {"reason": "population typed 70 for 7; household recorded twice",
    "operations": [{"op": "setValue", "row": "…k4", "field": "…p1", "value": 7},
                   {"op": "removeRow", "row": "…k9"}]}
   ```
   Once gate B is switched on, it makes revision 2, shown as "Edited by ‹user› · row …k4: population 70 → 7;
   row …k9 removed". Before that, the whole request is refused with 422 `operation-not-enabled` at
   `#/operations/1`.
7. **The phone re-sends S unchanged.** That is an unchanged re-send: nothing changes, and the phone is answered
   `updated`.
8. **The team leader edits S on the phone and re-sends it.** Its base version is 0, and server-side changes came
   after it, so a conflict `…c1` opens (`OPEN`); the phone is answered `updated`, and S shows
   `"hasOpenConflict": true`. A reviewer of the activity views `GET /api/v2/submissions/…7f3a/conflicts/…c1`
   and sees the base version, the current state and the phone copy side by side. The copy still holds the 23 rows
   now in …9c2e, so a plain accept would answer 409 `row-live-elsewhere`. Seeing nothing in the copy to take, the
   user sends `POST …/conflicts/…c1:keep` with `If-Match` set to the conflict's `ETag` from that view, and a
   reason: the conflict is `KEPT`, and S stays at version 2.
9. **A refusal.** Clearing a mandatory field without `"overrideMandatory": true` answers 422 with
   `"code": "mandatory-field-empty"` and `errors[0].pointer = "#/operations/0"`. The value is never repeated.
10. **A handover.** When V7 is handed to team T415, `POST /api/v2/submissions/…7f3a:move` with
    `If-Match: "2"` and `{"reason": "…", "destination": {"assignment": "…a15"}}` makes one revision with command
    `MOVE`. T312's phone may still re-send S: unchanged, it changes nothing; changed, it is refused today (E4124),
    and is now kept aside as a conflict, since a move came after its base version.

## 14. Open

- **Switch names** are kebab-case, from the glossary, chosen with each build step; step 3's are in §12.
- **The Arabic words** are to confirm with operations ([CONTEXT.md](CONTEXT.md)).
