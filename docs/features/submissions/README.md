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

**The creator's home is open for R1's design note,** leaning towards the identity record, beside the other facts fixed
at creation (engineering). Revision 0 can't supply it: a baseline names no user (code: its actor is the system,
`MIGRATION`,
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

**Engineering direction for the journal's design note** (N64 and N65, 2026-12-07), not the owner's words. It is the
first design note, reviewed before the spike (step 1):
- an envelope: the submission (its stream), the version and the previous version, the command, the time recorded and
  the payload's schema;
- one versioned payload: the submission's state at that version (the form version, the subject as `{type, id}`, the
  activity, the assignment, the progress status, whether it is deleted, the values); who and why (the actor, the user
  acted for, the reason) in a document of their own;
- evolution by a new payload schema, older ones upcast inside the journal's package, with no DDL. The database keeps
  only the log's own rules (append-only, versions in sequence, one revision per version); which command needs what
  lives in the command handler;
- one journal API, returning typed objects, never keys; an architecture test lets only the journal's package touch its
  table or payload;
- held uploads become part of the submission's own stream: a hold (with the input as received and its reason), a
  release and a discard are each recorded there; a re-send of a held upload is recorded next; the journal API computes
  current state from accepted revisions only; `held_submission` retires. (N65: the owner's note, marked "not sure", put
  held uploads in the journal; engineering first recommended an inbox apart, and reversed the same day after his
  challenge.) The note also covers inputs that name no submission, and practice uploads;
- reshaped before R1 (N64).

The design note decides whether revisions already stored are rewritten into the new shape.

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
  `PRACTICE`). How it is recorded is the journal's design note's (N65's direction, [the journal's
  shape](#the-journals-shape)).

## Writes

One command handler for every write, `SubmissionCommandService` (code, since 6.5.4): lock the submission, read its
head in its own statement, check, append (approved design). No guards (owner, N60). While 6.5.10 is still a rollback
target, the old row is also filled (approved design).

## Reads

- **One submission:** its head by primary key, 0.03 ms (measured), through `SubmissionHeadReader` (code, `develop`);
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

Before step 1: the journal's design note, its shape and API ([above](#the-journals-shape); engineering direction, N64).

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
