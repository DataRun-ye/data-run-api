# Submissions

The words for how DataRun records submissions: the journal and its revisions, the identity record, the format and the
reads.
Status: LIVING. Started on 2026-12-07 with the design the owner approved that day (N63). The words of the journal
moved here from [submission review's glossary](../submission-review/CONTEXT.md), unchanged in meaning. Words marked
**proposed** are chosen here before any code uses them; each is settled in the design note of the step that builds it.

- These are engineering words. Operations see history and "deleted", never these.
- Words shared with submission review mean the same in both: form, form version, field, row, submission, activity,
  assignment, place, placement, creator, created, entered.
- These words name what a revision records, never how the journal stores it: [the journal's
  shape](README.md#the-journals-shape).
- **API** gives the v2 spelling where a term has one.

## Language

### The journal

**Journal**:
The revision journal: every change of every submission, append-only, since 6.5.6. It is becoming the only truth for
submissions (owner, 2026-12-06, N60). Only the journal's package names its table (`SubmissionWriteOwnershipTest`);
some readers outside it still read keys of its state ([the journal's shape](README.md#the-journals-shape)).
_Avoid_: audit log, event store, change log

**Revision**:
One recorded change of a submission: its version, kind, command, actor, on-behalf-of user, reason, time, and the full
state after it. Operations see it as one change in the history. API: `revisions`.
_Avoid_: audit record, entry (a list's word), event

**Version**:
A submission's revision number: 0 at creation, plus one per revision; the `ETag`. Write "revision 3", never "v3", and
never a bare "version" beside a form version. API: `version`.

**Head**:
A submission's newest accepted revision. Its version is the submission's version, and the full state it recorded is
the submission's current state. Code reads heads only through the journal's API (`SubmissionJournal`), by submission
id.

**Current state**:
A submission's state now: the full state its head recorded (the values, the form version, the placement, its
progress status, whether it is deleted). What no write changes after creation (the form, the creation time, the
creator, when it was entered) is not current state; where each is kept is in [What a revision
records](README.md#what-a-revision-records). *Payload schema 1 keeps the progress status (the design sweep's decision
3, corrected 2026-12-08, which had dropped it). Phones never send it (the mobile repository's
`data_submission.extension.dart:10`, commented out from 5.2 to 6.1.2), but API callers on the legacy route can, the
upload writes it, and conflict detection compares it
([`ComparedState.java:14-16`](../../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/conflict/ComparedState.java#L14-L16),
[`ConflictComparison.java:42`](../../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/conflict/ConflictComparison.java#L42)).*
_Avoid_: the row, for `data_submission`'s state columns: a copy kept while the journal is not yet the only write target

**Baseline**:
The revision that recorded a submission's state when the journal started, or after a gap; history begins there.

**Kind**:
What a revision did: `CREATE`, `UPDATE`, `DELETE`, `RESTORE`, `BASELINE`. An effect, derived from consecutive accepted
states and never stored in the new shape: `CREATE` for the first accepted revision, `DELETE` or `RESTORE` when deleted
flips, `BASELINE` for the commands `MIGRATION` and `GAP_REPAIR`, `UPDATE` otherwise ([the journal's
shape](README.md#the-journals-shape)). Today's revisions still store it.
_Avoid_: type (an item's family is its item type)

**Command**:
Which action made a revision: `UPLOAD`, `LEGACY_UPLOAD`, `HELD_RELEASE`, `ADMIN_DELETE`; submission review adds `EDIT`,
`MOVE`, `SPLIT`, `DELETE`, `RESTORE`, `CONFLICT_ACCEPT`, one per changing method. In v2 code a command is also any
changing request.

### The journal's shape

Proposed by the journal's design note and decided in its review (engineering, 2026-12-07; [the journal's
shape](README.md#the-journals-shape)). Each is settled, renamed or dropped by the step that builds it.

**Item** (proposed):
One entry of the journal, of one item type, at one version of its submission's stream. An accepted revision is an
item of type `REVISION`.
_Avoid_: entry (a list's word), event, record

**Item type** (proposed):
An item's family: `REVISION` (accepted state); from the lifecycle move, `HOLD`, `DISCARD`, `PHONE_COPY` and `KEEP`.
Every read of current state, history and revisions reads `REVISION` items only.
_Avoid_: kind (a revision's effect), type (alone)

**Stream** (proposed):
A submission's items in version order. From the lifecycle move, its holds and the phone copies kept aside as its
conflicts are items in it too.
_Avoid_: event stream, log (alone)

**Envelope** (proposed):
What an item carries for the journal's own job, as columns: the submission, the version and the previous version, the
item type, the command, the time recorded, who acted (the actor, a system actor, the user acted for) and the payload's
schema.
_Avoid_: header, metadata

**Payload** (proposed):
An item's one versioned document. A revision's payload is the submission's state at that version: the form version,
the subject, the activity, the assignment, the progress status, whether it is deleted, when it was entered, and the
values. Not the outbox's `payload` column, a copy of `form_data` that no code reads.
_Avoid_: body, data (alone)

**Payload schema** (proposed):
Which shape an item's payload has, a small number on the item: 0 for today's columns, 1 for the payload above, 2 for
the canonical format. Older schemas are upcast on read, inside the journal.
_Avoid_: version (a submission's revision number), format (the values' format)

**Detail** (proposed):
An item's document of the command's own facts, kept apart from the state: the person's reason, a baseline's time its
state was reached, and from the lifecycle move what a decision decides. Submission review's spec uses the same word
for the same job.
_Avoid_: attribution (who acted is in the envelope), metadata

**Accepted revision**:
A `REVISION` item: a state the server accepted. A submission whose stream holds none is not yet accepted.

**Entered**:
When the form was filled on the phone: the start and end times the upload that made an item carried, as received. A
server-side change carries the previous state's; an item whose upload's own times were never recorded has none.

**Progress status**:
The progress of the work, `PLANNED` to `CANCELLED`, as an upload sends it: phones never send it, API callers on the
legacy route can (see Current state). API: `progressStatus`. Today's revisions store the legacy value's name; the
journal maps each value explicitly, never by name, and a test fails on a legacy value it does not map.
_Avoid_: flow status (the code's old name, `FlowStatus`), status (alone)

**The lifecycle move** (proposed):
The steps, from R2 at the earliest, that turn holds and the phone copies kept aside as conflicts into items of their
submission's stream, and retire `held_submission` and `submission_review.conflict`.

### Identity, subject and context

**Identity record** (proposed):
What `data_submission` shrinks to once the journal is the only truth: the facts fixed at creation. The id and the
client's uid, made at first contact; the form, the creator and the created time, set exactly once when the first
accepted revision is appended ([README](README.md#the-journals-shape)). Whether the activity belongs there too is the
spike's question. API: `Identity`, which carries no uid: the client's uid is looked up only at the edge. Nor does it
carry the serial number the database assigns: only the old analytics key by it, and their adapter reads it from the
row (N63; corrected 2026-12-08, the design sweep's decision 3).
_Avoid_: record alone (the lists feature's word, and the feed's), the row

**Subject**:
What a submission is about: a typed reference by id, recorded on each revision (decision A3; owner, 2026-11-27, N46).
For all of today's data it is an org unit, which is also the place. Other types arrive only with the forms that need
them. Installed phones don't send it, so it is derived from the assignment. A party named in a row, such as a team or
a household, is row data, by id, not a second subject (owner, 2026-11-30, N49's correction). In the feed:
`subject_type`, `subject_id`.
_Avoid_: target, about, owner

**Operational context** (proposed):
What surrounds collection without being the collected data: access, assignments, teams, roles and planning. It is
owned apart from submissions (owner, N33, N34, N49). A revision keeps what is needed to understand its history at
capture, and history is never re-derived from today's context (N49's caution).
_Avoid_: metadata, configuration (alone)

### The format

**Phone format**:
The document a phone sends and the server stores today: values nested by section and keyed by element name, repeat
rows carrying `_id`, `_index`, `_parentId` and `_submissionUid`. The submission normalizer translates it on read. It
stays the installed phones' upload contract, at the edge.
_Avoid_: raw format, legacy format (alone)

**Canonical format** (proposed):
DataRun's own format for a submission's state, the target from step C (design approved 2026-12-07, N63): values keyed
by a stable field id (the owner's note N1, 2026-11-24, captured), plain sections as layout only, repeating sections as
rows with ids, references as ids. Uploads are translated into it only inbound, at the edge. Whether rows sit inside
the revision or as child records (N2), and what gives a field its stable identity (N4), are open for the spike.
_Avoid_: standard format (it reads as an outside standard; the owner keeps "standards" for external exchange, N6),
normalized format (the normalizer's output today)

### Reads

**Read model**:
A copy of submissions' state derived from the journal and kept for reading. There is none now: reads come from the
journal, and one is added only when a measurement shows a need (owner, 2026-12-07). The feed was built as one, and is
parked (design approved 2026-12-07, N63).
_Avoid_: projection (alone), view (a review capability, and a database word)
