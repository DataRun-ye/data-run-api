# Submissions

Status (2026-12-07): DIRECTION APPROVED; EVERY STEP IS A PROPOSAL, NOT BUILT. The owner approved the design and its
sequence on 2026-12-07: "i can accept your recommendation, but at each step the contracts, and separation, and shape
is carefully thought about and designed, not taken blindly" (N63). So each step below starts with a design note (its
contract, separation, shape and origins), reviewed before it is built. The words are those of [CONTEXT.md](CONTEXT.md).

This folder is the one home for how DataRun records submissions: what the truth is, what a revision records, its
format, how writes and reads work, and the order of the steps. Elsewhere, and pointed to from here:
- who may review, and how: [submission review](../submission-review/README.md);
- who may do what: [access scope](../access-scope/CONTEXT.md);
- how each legacy piece leaves: the [exit register](../../agent-context/legacy-seams.md#exit-register).

**Origins.**
- **owner** with an N number: the owner's register.
- **owner** with a date only: a direction recorded in the design he approved on 2026-12-07 (N63); no register entry
  keeps his words.
- **approved design**: an engineering proposal the owner accepted on 2026-12-07 (N63).
- **engineering direction**: a direction recorded in the register for a design note (N64, N65), not the owner's
  words; the design note settles it, reviewed before it is built.
- **measured**; **code**, with its release or `develop`.

## Direction

- **The journal is the only truth for submissions** (owner, 2026-12-06, N60: "can't it just be an interface read from
  the journal on the fly for the current time, until we see a need to project"). `data_submission` loses its
  authority and shrinks to an identity record (approved design).
- **Reads come from the journal.** A read model is added only when a measurement shows the journal can't meet a need
  (owner, 2026-12-07).
- **Minimal by default:** nothing goes into the journal before the mechanism that needs it, and that mechanism
  defines it (owner, 2026-12-07).
- **The core is strict:** past mistakes, such as legacy data that doesn't map, are fixed, migrated or retired, never
  designed around (owner, 2026-12-06 and 2026-12-07).
- **No database guard holds two stores together** (owner, 2026-12-06, N60: "I hate guards at the database level if the
  reason is a dept"). The journal's own rules stay: append-only, contiguous versions, one revision per version.
- **Data collection is separate from the operational context** (owner, 2026-11-26, N33 and N34; 2026-11-30, N49). A
  revision keeps what is needed to understand its history at capture; history is never re-derived from today's
  context (N49's caution).
- **The old analytics and the outbox never shape the core** (owner, 2026-12-06, N58(4); 2026-12-07, N63). If they
  need something the core doesn't have, they adapt or do without. How long they stay, how they reach the core (one
  adapter, `CurrentSubmissionReader`, as the target) and the two places where the core still writes to them: the [exit
  register](../../agent-context/legacy-seams.md#exit-register).
- **data-run-api evolves "through proper datarun versioning, strangling, timed cutover"** (owner, his message of
  2026-12-06, his words). The upcoming app is the first client on the canonical contract, before old contracts are cut
  over (approved design).

## What a revision records

This is the content, not the storage: how the journal stores it is [the journal's shape](#the-journals-shape).

A revision, one per version, records only (approved design):
- the submission, its version, the form version that types its values, the kind of change, and the command that made
  it (code, since 6.5.6); also whether the submission is deleted at that version, so the head answers "deleted now?"
  without walking back. A delete is an appended revision, never a flag changed in place;
- the state: the phone format today (code); the canonical format after step C;
- the placement, per decision A3 (owner, 2026-11-27, N46): the subject; the activity; the assignment the work was done
  under, which may be empty. No team: it is read from the assignment, since a used assignment keeps its team, org unit
  and activity (`E1124`, code since 6.5.9);
- the actor, the user acted for, the free-text reason, and when it was recorded (code);
- when it was entered: the start and end times the phone recorded, as the phone sends them (approved design). Today
  they are stored on `data_submission` only, not on revisions (code:
  [`StoredSubmissionJdbcReader.java:31-33`](../../../src/main/java/org/nmcpye/datarun/submission/normalized/jdbc/StoredSubmissionJdbcReader.java#L31-L33)).

Nothing else: minimal by default. Today's revisions also copy the submission's other uids, codes and labels (code,
6.5.6). From R1, revisions record A3's placement and no team copy; whether revisions already stored are rewritten,
the journal's design note decides ([below](#the-journals-shape)).

The identity record keeps the id, the client's uid, the form and the creation time (approved design). The uid is an
alias for installed phones only, retired with them: engineering's id plan, which the owner accepted on 2026-11-24
(N6). Whether the activity belongs there too is the spike's question: search was fast only with it there (measured,
step M).

**The creator lives in the identity record** (the journal's design note, [below](#the-journals-shape)), set once with
the form and the created time when the first accepted revision is appended. Revision 0 can't supply it: a baseline
names no user (code: its actor is the system, `MIGRATION`,
[`20261124-submission-revision-baseline.xml:35`](../../../src/main/resources/config/liquibase/changelog/data_submission/20261124-submission-revision-baseline.xml#L35)),
and a split-off keeps its source's creator ([submission review's glossary](../submission-review/CONTEXT.md), creator)
while its revision 0 names who split it. Search filters by creator (owner, 2026-12-03, N52). Today the creator is
stored on `data_submission` by user id, `created_by_user_id` (code, 6.5.10).

## The journal's shape

**Today** (code, 6.5.10): one table, `journal.submission_revision`, described in the [interface
map](../../agent-context/active-production-interface.md#change-record-journalsubmission_revision). Measured with N64:
twelve columns; seven rules tying commands to columns; a copy of the old row's other columns, which code in three
packages outside the journal reads by key; and an assignment index on a legacy key.

**The owner's note** (2026-12-07, N64, his words): "can't it really be just `{type, id}` contract in one column or part
of the submission envelope to make versioning future evolution of the envelope easier... the jounal should have a
clear and clean api with the rest of the system by the way, we are not exploading dependency to the journal properties
everywhere."

**Engineering direction for the journal's design note** (N64 and N65, 2026-12-07), not the owner's words: an
envelope, one versioned payload, evolution by payload schema with upcasting inside the journal, one typed API, and
held uploads in the submission's own stream. (N65: the owner's note, marked "not sure", put held uploads in the
journal; engineering first recommended an inbox apart, and reversed the same day after his challenge.)

**Decided by the journal's design note** (step 1's note, revision 1, and its adversarial review's decisions, both
2026-12-07; engineering, reviewed; the private review notes hold them, and this section is their tracked record).
Words marked *proposed* in [CONTEXT.md](CONTEXT.md) are settled by the step that builds them.

- **The item.** The journal holds *items*; an accepted revision is the item type `REVISION`. Each item is:
  - **the envelope** (columns): `submission_id` (the stream), `version`, `previous_version`, `item_type`, `command`
    (the intent), `recorded_at`, `actor_user_id`, `actor_system` and `on_behalf_of_user_id` (who, as columns with
    their foreign keys, which keep a user who acted from being deleted), and `payload_schema`;
  - **the payload** (one document, schema 1): the state per decision A3, by id: `{formVersionId, subject: {type, id},
    activityId, assignmentId|null, progressStatus|null, deleted, entered: {start, end}, document}`. No team (read from
    the assignment), no labels, no creator;
  - **the detail** (one document): the person's reason, and for a baseline the time the state it recorded was
    reached. From the lifecycle move, a decision's `decides` (the item it decides).
- **Not stored:** the kind. It is an effect, derived from consecutive accepted states: `CREATE` for the first accepted
  revision, `DELETE` or `RESTORE` when `deleted` flips, `BASELINE` for the commands `MIGRATION` and `GAP_REPAIR`,
  `UPDATE` otherwise. No stream type (a catalog-only column if ever needed), no item id (an identical re-send is a
  no-op instead), no journal position.
- **`payload_schema`:** 0 is today's columns (`kind`, `reason`, `form_data`, `metadata`), 1 is the payload above, 2 the
  canonical format (step C). Every item has exactly one shape, named by its own `payload_schema`. Readers upcast older
  schemas inside the journal. The 0-to-1 upcaster turns stored uids into ids, so it is allowed only as a bounded
  transition, which R2 removes by converting every item once.
- **Entered, one meaning:** the capture times the upload that made the item carried. A server-side change carries the
  previous state's. An item whose upload's times were never recorded has none: the row's times belong to the creating
  upload only, since an update never changes them (code).
- **The identity record** (what `data_submission` shrinks to): the id and the client's uid, made at first contact.
  The form, the creator and the created time are set exactly once, when the first accepted revision is appended, and
  never edited. Pre-journal submissions already have them on the row; a split-off sets them in its split command.
  The serial number the database assigns in the first insert is not part of it: only the old analytics key by it, and
  they never shape the core (N63), so it stays on the row and their adapter reads it there (`CurrentSubmissionReader`,
  through `LegacyRowFields`). *Corrected 2026-12-08 (the design sweep's decision 3): the identity record and
  `Identity` carried the serial number.*
- **Lifecycle items**, built at *the lifecycle move* (three releases from R2 at the earliest), not before: a hold
  (`HOLD`), a discard (`DISCARD`), a phone copy kept aside as a conflict (`PHONE_COPY`) and a resolver's keep (`KEEP`)
  are items in the submission's stream. A release and an accept are the accepted revisions themselves. Refused
  releases are not items: a rejected request is not a fact. Accepted current state is the newest `REVISION`. The
  command handler holds the append rules, under the submission lock; `held_submission` and
  `submission_review.conflict` retire. Its own design note starts from the review's findings.
- **One API, typed, ids only** (the journal's API): reads of a submission by id and in batches (`Submission`: its
  `Identity`, which carries no serial number, and its `Head`), the head versions, and a submission's accepted revisions
  (`Revision`); the state as `State`, its values as `Document` with their format. Every read
  returns `REVISION` items only. The named query `assignmentUsed` answers the assignment guard from the journal only.
  Cut until a consumer exists: the hold API, a submission's items of every type, `versionsAfter`, and one revision by
  version (built with its route, `…/revisions/{version}`, in submission review's build step 3).
- **The client's uid is an edge concern** (owner: the design and its history use ids, never uids). The identity record
  keeps the phone's uid for matching re-sends, and one lookup takes it: a submission by its client's uid, which only
  the edges that receive the uid may call, by an architecture rule naming each caller: the old analytics' adapter
  today, and the v1 upload edge (the write path's uid matching) once it asks the journal, from R1.
  Nothing else in the API, in payload schema 1 or in a named query takes or returns a uid, so `Identity` carries none
  (the review had put the client's uid on it; the owner's decision on ids came after).
- **Expand, then contract:** E (step 1's release) adds the columns and reads both shapes, item by item, but still
  writes today's; R1 writes schema 1 only, once 6.5.10 is no longer a fallback; R2 converts every schema-0 item once,
  by copy and transform into a new table, the old one archived; R3 drops the legacy columns. Each release rolls back by
  image alone, and no database guard keeps two shapes agreeing.

Revisions already stored are rewritten once, at R2. Until then they keep today's shape, and the journal reads them
through its upcaster.

**Built: release E** (code, branch `feat/journal-e`, not released):
- the expand (changeset `20261207-01`): `item_type`, `payload_schema`, `payload`, `detail`; `kind` and `metadata`
  nullable from schema 1 only (a check keeps both on every schema-0 item); only the version check replaced; an index
  on the schema-1 assignment. Its rollback refuses once an item of another schema or type exists;
- the journal's API, `SubmissionJournal`, reading both shapes, accepted revisions only, its legacy edge `ItemReader`
  turning stored uids into ids; `recordRowChange` for the write path, which still writes today's shape and the kind.
  Its types carry only what main code reads (the release's review, 2026-12-08); each member left out comes back with
  its first reader: the capture times (`entered`), which R1's payload records (N49); a revision's derived kind; the
  head's command (each `Revision` carries its own); and the canonical format's value of `Document.Format`, with step C;
- every reader through it: conflict detection, the old analytics' adapter (`CurrentSubmissionReader`, which reads the
  serial number, the creator's login and the start time from the row, legacy reading legacy), the parked feed (its paging and entry times
  stay on the row) and the assignment guard (`assignmentUsed`; its held-upload query stays). No reader outside the
  journal reads a stored key;
- the gap repair removed;
- proofs: 6.5.10's insert and its gap repair, as released, succeed on E's schema; E's items equal 6.5.10's for the
  same upload (`JournalParityIT`, a first upload already deleted and a release by filter included), but where a
  head and its row disagree on `deleted`, which only a change outside a revision leaves, E takes the stored kind from
  the head and 6.5.10 from the row: the head's is the kind count Z14 derives (the release's review, 2026-12-08); the
  old analytics' output is unchanged (`OldAnalyticsOutputIT`, a golden dump recorded before the move), and
  `scripts/ops/old-analytics-journal-reads.sql` counts on a database the submissions where it would not be, and what
  R3 changes;
- the module freeze: the journal is its own module in the [module map](../../agent-context/module-map.md) and
  `ModuleBoundariesTest`, reached only through `SubmissionJournal`. E retired none of step 1's recorded debt; the map
  says which release retires each part ([step 1 at release E](../../agent-context/module-map.md#step-1-at-release-e));
- not yet: the staging rehearsal (an upload burst, a rollback to 6.5.10 with uploads, a re-upgrade, the integrity
  checks, the counts above and Z14).

## The format

- **Today:** the phone format, stored as received and translated on read by the submission normalizer (code).
- **Target, from step C:** the canonical format, translated only inbound, at the edge (approved design). Plain sections
  are layout, and values are keyed by a stable field id (the owner's note N1, 2026-11-24).
- **Open, for the spike:**
  - rows inside the revision, or as child records (the owner's note N2): arrays keep the values index working
    (measured); child records suit row-level edits and splits;
  - what gives a field a stable identity (N4: the data element or the form's field), settled before step C.
- **An upload that fails validation is to be held, not refused,** so no field data is lost (approved design). This
  hold is new: today an upload is held only before its campaign's go-live or from a practice session (code, since
  6.5.0: [`HoldReason`](../../../src/main/java/org/nmcpye/datarun/jpa/intake/HoldReason.java) has `BEFORE_GO_LIVE` and
  `PRACTICE`). It is recorded as a `HOLD` item, from the lifecycle move ([the journal's shape](#the-journals-shape)).

## Writes

One command handler for every write, `SubmissionCommandService` (code, since 6.5.4): lock the submission, read its
head in its own statement, check, append (approved design). No guards (owner, N60). While 6.5.10 is still a rollback
target, the old row is also filled (approved design).

## Reads

- **One submission:** its head by primary key, 0.03 ms (measured), through the journal's API, `SubmissionJournal` (code,
  release E);
  its history from the journal.
- **Search:** over canonical-format heads, with a values index and placement indexes. Measured in step M on
  2026-12-07 (branch `spike/search-heads`; the report is in the private review notes):
  - p95 at or under 69 ms on staging's 68,907 submissions, and at or under 61 ms at a million synthetic ones;
  - the indexes cost about 0.05 ms per append;
  - phone-format heads can't be searched by field, so search waits for step C;
  - an unfiltered text `contains` that matches little passes 1 s somewhere between about 170,000 and 320,000
    submissions (reasoned from the measurement); the trigram index that answers it can't be on the upload path
    (measured);
  - not measured: production hardware, the campaign's 70-row village shape, concurrency.
- **No read model now.** The [feed](../submission-feed/README.md) is parked (approved design). Whether it returns or
  retires waits on the owner's answer about DataRun's reports.

## The sequence

Proposals approved on 2026-12-07 (owner, N63). Each starts with its design note, reviewed before it is built.

| # | Step | Needs | Checked by |
| --- | --- | --- | --- |
| 0 | Docs pass: what is decided folded in, what is superseded marked; the exit register in `legacy-seams.md` | — | a review of the docs against their origins |
| 0b | The debt store, rules D1 to D4 ([module map](../../agent-context/module-map.md), `src/test/resources/archunit-debt/`): the dependencies across modules and on the generic object model are recorded as debt and can only shrink | 0 | `ModuleBoundariesTest` fails on a new one |
| 1 | Spike, one throwaway pass on staging's data: what a revision records per A3, and the identity record; the write appending first, with upload latency; the canonical format and N2's rows; N4's field identity; legacy data that doesn't map (counts); search on real shapes | 0 | its results become the build plan |
| 2 | The v1 submission reads retire (owner, 2026-12-06, N61): `/objects` answers an empty page to everyone; the other four reads are removed | — | goldens (the deliberate `/objects` change) |
| 3 | **R1:** the write appends first; revisions record A3's placement; no team copy; the old row still filled for 6.5.10 | 1 | parity on the kept fields; uploads against 6.5.10 |
| 4 | Submission review's reading: role lines (with N62's optional end), view, history, notes, from the journal. *Moved 2026-12-08 to step 7, after C (engineering, the design sweep's decision 1); role lines superseded (owner, N69; decision 2)* | 3 | its tests |
| 5 | **R2:** the old row stops | 6.5.10 out of the rollback window | an R2-to-R1 drill |
| 6 | **C:** the canonical format (N4 settled; legacy cleanup; edge translation; hold) | 5 | every head converted; the cleanup's counts |
| 7 | Submission review's search, on canonical heads; with it, from 2026-12-08, its reading (view, history, notes, the form dictionary) in canonical terms (engineering, the design sweep's decision 1) | 6 | the measured shapes on real data |
| 8 | The sync contract: the work interface, designed after the mobile repository's local work projection; then the new app's contracts | in parallel, from 1 | its own design and spike |
| 9 | Submission review's changes (its build steps 4 and 5): edits, delete and restore, conflict decisions, move and split, as appends in the canonical format | 6 | their designs |
| 10 | **R3:** the row's state columns dropped; the outbox and the old analytics retired, on their exit-register condition | R2 out of the rollback window | drills |

Before step 1: the journal's design note, its shape and API ([above](#the-journals-shape); engineering direction, N64),
reviewed on 2026-12-07. Its first release, E, ships readers before writers: it reads both shapes and still writes
today's, so it rolls back to 6.5.10 by its image. R1 waits for E (reviewed decision).

Step C stays after R2, so the old row never has to be rendered from the canonical format. Changes come after C, so no
write direction back to the phone format is ever built.

## Open, for the owner

- **DataRun's reports:** in the coming months, will they need more than search and reading one submission? The answer
  decides the feed.
- **GitHub upkeep:** api #43 was resolved by 6.5.9, and #38, #46 and #47 are stale. Updating or closing them posts
  publicly, so it waits for his go.

## Files

| File | Role |
| --- | --- |
| [CONTEXT.md](CONTEXT.md) | The glossary: the journal's words, the identity record, the formats, reads. |

There are no ADRs and no specification yet: an ADR records what a spike settled (engineering rule), and the spike is
step 1.
