# Submission feed

The words of the submission feed: DataRun's own current-state read model of submissions, for its reporting and
analytics; how a reader reads it, and how the publisher keeps it complete. Status: LIVING. Contract version 1 is
proposed and reviewed (2026-11-25), revised before its first publication (2026-11-27), written in DataRun's own terms
(2026-12-01), and the feed is built to it and switched off; its first publication waits for phase B. **Parked
2026-12-07** (N63): history only ([README](README.md)).

- These are engineering words; operations see none of them.
- Words shared with [submission review](../submission-review/CONTEXT.md) mean the same in both: form, activity,
  team, org unit, submission, row, entry (a list entry only), version, deleted, created, entered, placement,
  split-off, position, field id, data path, unmapped value, head, outbox, ETL.
- The feed's words are DataRun's. Words first taken from an outside copying tool were reviewed on 2026-12-01: each
  was kept only where it is the right word for DataRun ([Words reviewed](#words-reviewed-2026-12-01)).

## Language

### The feed and how it is read

**Feed**:
DataRun's current-state read model of submissions, in schema `feed`. A reader reads the current state, or what
changed since a position, and keeps the newest record of each key.
_Avoid_: change log, history (the journal's), export

**Feed table**:
One table of schema `feed`: `submission`, `submission_row`, `form_field`, `form_section` and `freshness`.
_Avoid_: stream

**Record**:
One row of a feed table. Not a submission; in the lists feature a record is a source line.
_Avoid_: row (a submission's row), entry, event

**Position**:
The feed's total order: one number per record, from one sequence for both submission tables, assigned by the
publisher in commit order. A reader by position keeps the last position it read and reads from it again.
_Avoid_: cursor, cursor field, offset, seq, sequence number; position for a row's place among its siblings (its row
index)

**Reader**:
What reads the feed: DataRun's reporting and analytics, with SQL, as the reader role. It reads the current state, or
what changed since a position, at least once.
_Avoid_: consumer, downstream, destination

**Current record**:
The one record a key has in a feed table: its newest. A reader that keeps its own copy keeps, per key, the record
with the highest position.
_Avoid_: state, snapshot (the journal's revisions hold snapshots)

**Deleted record**:
A record with `deleted = true`: a deleted submission, or a row no longer in its submission's current state. It keeps
its last values, and a reader filters it out by that column. _Tombstone_ in prose only.
_Avoid_: tombstone as a name, or in Kafka's sense (a record with a null value); void; removed record

**Reader role**:
The database role DataRun's reporting reads schema `feed` as, named by the setting `datarun.feed.reader-role`. At
every start the grants on `feed` converge to it: USAGE on the schema, SELECT on its tables and on tables added later,
and nothing for any other role. With no role named, no grant is made or revoked.
_Avoid_: reading role, feed user

### What a record holds

**Submission**:
One filled form sent from a phone, as in submission review: one record of `submission`, live or deleted.

**Row**:
One repetition of a repeating section in a submission, as in submission review: one record of `submission_row`,
keyed by its submission and its row id.
_Avoid_: repeat row, event, child record

**Row id origin**:
Whether a row id is the row's own stored id (`STORED`) or derived from its place (`DERIVED`), because none is stored,
or an empty one, or one an earlier row of the submission already has. A derived id changes when an earlier sibling is
removed.

**Row index**:
A row's 1-based place among its siblings.

**Section**:
A group of fields in a form version; a repeating section holds rows. Known by a derived section id, since form
definitions carry none that is usable.

**Version**:
The submission's revision number that a record shows, as in submission review. A row's **changed in version** is
the submission's version when the row's record last changed.
_Avoid_: `submission_version` (a dead column's name), version alone for a form version

**Placement**:
Where a submission belongs, as in submission review: its assignment, and so its team, org unit and activity. Published
after decision A3 (owner, 2026-11-27, N46) as its activity, its subject (today the org unit) and the assignment the
work was done under, whose team is read from the assignment at publication; the team the submission stores is not
read. Only the activity is required.

**Subject**:
What a submission is about, typed: `subject_type` and `subject_id`. For all of today's data an org unit
(`ORG_UNIT`), which is also the place. Later types are optional columns of the same shape.
_Avoid_: location, village (one activity's org-unit level), target

**Creator**:
The user who first sent a submission, as submission review defines it (for a split-off, the source's creator),
published as `created_by_user_id`, the creator's user id as stored on the submission, beside `created_at`. Empty when
none is stored: the submissions migrated from MongoDB, and any whose login named no single user when the stored id was
filled. Not an editor: who changed a submission, and how, is not published.
_Avoid_: actor, author, uploader (submission review's word for whoever sends a copy), owner

**Created**:
When DataRun stored the submission (`data_submission.created_date`): an upload's receipt, a go-live release's time,
or a split-off's split time.
_Avoid_: received (it is not the first receipt for releases and split-offs)

**Entered**:
The phone's start and end times for filling the form.

**Changed at**:
When the change a record shows was recorded. Never an order to read by: it does not follow commit order.

**Field id**:
The id of the data element a field carries, as in submission review: the same in every version of the form, through
renames, type changes and moves.
_Avoid_: element, canonical element (analytics' old key), path

**Field values**:
One container's values keyed by field id: a submission's top-level values, or one row's. Reference values are ids.

**Reference value**:
A stored value that names something DataRun holds: an option of the field's option set, a team, an org unit, an
activity, a user or a list entry. Published as that row's id, never as a code, a label, a uid or a login. An entity
value names no target yet, so it is always kept apart. It resolves when its record is published, and again at a
republication.

**Unresolved values**:
One container's reference values that name nothing, or name several, kept whole by field id and never dropped; for
a multi-select, its elements that name nothing, beside its resolved ids. A username that names no user is kept as the
marker `LOGIN_WITHHELD`, never as its login. Counted as `REFERENCE_UNRESOLVED`. An empty text is no answer, so it
is neither published nor kept apart.
_Avoid_: unmapped values (values no field keys), invalid values

**Data path**:
Where a value sits in a stored document: the stored keys from the root, joined by dots. A section path is a data
path.

**Unmapped values**:
Stored values no field keys, kept whole at their data path and never dropped: mostly values at paths no version of
the form defines, also a second value for a field that already has one. Where that field is known and is a username,
the value is published as the marker `LOGIN_WITHHELD`, never as its login; a value at a path no version defines has no
known type, and is kept as stored.

### The dictionary and freshness

**Dictionary**:
The tables `form_field` and `form_section`: every form version's fields and sections, with names, labels, value
types and option sets. It is submission review's form dictionary, as tables.
_Avoid_: metadata, element

**Freshness**:
The one-record table `freshness`: how far the feed has got, and what waits.
_Avoid_: status

**Backlog**:
Recorded changes, still being processed, whose version the feed does not hold yet. It counts the feed's own state only,
whatever DataRun's other outputs did with a change.

**Pending**:
A change whose feed part failed and waits for a retry.

**Dead**:
A change of the feed's given up on: a pending change past the attempt cap, kept with its reason code until a fix lets
reconcile publish its submission.

**Heartbeat**:
The signal sent after each successful poll of the runtime that applies the outbox's changes, only while the feed is
within its freshness target and nothing is dead; its absence raises an alert. Until tall and events retire it is that
runtime's heartbeat, which the feed's freshness also gates; once they retire, it is the feed's.

### Keeping it complete

**Publisher**:
The feed's single writer, inside DataRun. Internal.

**Submission normalizer**:
The module that turns a stored submission into values keyed by row id and field id, typed by the form version, for
the publisher and for submission review (`SubmissionNormalizer.normalize`). It never throws on data: it flags what it
meets instead, and counts each normalization flag per submission (such as `PATH_NOT_IN_FORM` or `DUPLICATE_ID`).
_Avoid_: translation (in DataRun, label translations), translator

**Head**:
A submission's newest revision in the journal.

**First publication**:
The server's write of every submission's head when the feed starts. An admin starts it at a chosen hour once the feed
is switched on (`/management/feedpublication`); the publisher writes the heads in id order, in batches behind the live
backlog, and keeps its mark, the last submission it has passed, so a restart goes on from there. Once it has written
every head it passed, it sets `first_publication_completed_at`, and reconcile repairs the feed from then on.
_Avoid_: initial load, backfill, snapshot

**Republish**:
Writing a scope's current records again: the same versions, new positions, references resolved again. An admin marks
the scope (every form, one form, or listed submissions; `/management/feedpublication`), and the publisher writes the
marks behind the live backlog, skipping a record whose held version is newer than its head.
_Avoid_: refresh

**Reconcile**:
Finding and publishing every submission whose published version differs from its head: at start, at switch-on and
nightly. It repairs after the first publication, never in its place: until the first publication has completed, it
publishes none the feed lacks and counts them in `unpublished`. Not an activity's reconciliation form.

**Crosswalk**:
The published map from analytics' `canonical_element_id` to `field_id`, for re-pointing reports that read tall
(`scripts/feed/crosswalk.sql`).

**Agreement harness**:
The check, counts only, that the submission normalizer agrees with the feed spike's oracle on every head of the
journal: mapped values by field id, unmapped values by data path, rows by id, and the form and form version. It runs
read-only on a restored clone the operator names, on a lab host from its bundle (`scripts/feed/agreement.sh`),
before the feed is switched on.
_Avoid_: reconcile (the publisher's), integrity check (`scripts/integrity`), verification

## Words to avoid

| Avoid | Why | Say instead |
| --- | --- | --- |
| stream | An outside copying tool's word for a table it reads | feed table |
| cursor, cursor field | An outside tool's saved mark; the feed's order is its own | position; the last position read |
| sync, sync mode | An outside tool's operation and its settings | read; read from a position |
| initial load | An outside tool's first read | first publication (the server's) |
| refresh | An outside tool's re-read | read the tables again; republish (the server's) |
| consumer, downstream | The feed is DataRun's model, which no outside party sets | reader; reporting |
| state | Several meanings; once an outside tool's saved mark | current record; the last position read |
| status (bare) | Several meanings | freshness; deleted |
| snapshot | The journal's revisions hold snapshots | current record; first publication |
| element, offset, seq | Vague, or another system's word | field id; position |
| entry, for anything but a list entry | It means a list entry, as in submission review | record; pending change |
| received | Not the first receipt for releases and split-offs | created |
| `submission_version` | A dead column's name | version; changed in version |
| void | The stored state is deleted | deleted |
| translation (for reading stored submissions) | Means label translations in DataRun | submission normalizer; normalize, normalized |
| command, actor | The journal's columns; the feed publishes neither | — |

## Words reviewed (2026-12-01)

The feed's first design borrowed an outside copying tool's words. Each was judged by the feature's vocabulary rule:
keep a word only if it is the right one for DataRun (owner, 2026-12-01: DataRun owns its model).

| Word | Decision | Why |
| --- | --- | --- |
| stream | Dropped: **feed table** | DataRun publishes PostgreSQL tables in schema `feed`; a stream is how one tool names a table it copies |
| record | Kept | One row of a feed table. `row` already names a submission's repeating-section row in DataRun, and record is the database's general word, not one tool's |
| cursor field | Dropped: **position** | The feed's order is its own column; a reader's mark is the last position it read |
| current record | Kept, redefined | Each key has one record in its table; the word now says that, not what a deduplicating copy keeps |
| sync mode, initial load, refresh | Dropped | Operations of an outside tool; DataRun's are reading, the first publication and republication |
| consumer, downstream | Dropped: **reader** | The reader is DataRun's reporting; no outside party is the feed's authority |
| reader role | Kept | It names the database role reporting reads as; the role is kept (engineering, 2026-12-01; contract, Revisions) |
