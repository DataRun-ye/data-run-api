# Submission feed: contract, version 1

**Status (2026-12-07): PARKED, history only** ([README](README.md)): never published, so no reader holds it
to this contract. Its §14 and Rollout are superseded: the feed no longer replaces tall, events and pivots (N63); their
exit is in the [exit register](../../agent-context/legacy-seams.md#exit-register).

Earlier status: PROPOSED AND REVIEWED (2026-11-25); BUILT AND SWITCHED OFF (2026-11-26); REVISED BEFORE ITS FIRST
PUBLICATION (2026-11-27): placement after decision A3, the creator, and reference values as ids, with what names nothing kept
apart; written in DataRun's own terms (2026-12-01). It is still version 1, since nothing has read it yet (owner N37).
The first publication waits for phase B. What is built: [README.md, Built](README.md#built). The words are those of
[CONTEXT.md](CONTEXT.md).

The feed is DataRun's own current-state read model of submissions, for DataRun's reporting and analytics (owner,
2026-12-01): tables in schema `feed`, written by one publisher inside DataRun and read with SQL. DataRun owns this
model, and it is the only interface through which DataRun publishes data; it is not shaped for any outside tool.
Reporting reads the current state (owner, 2026-11-25), so the feed publishes the current state of every submission
and its creator, who first sent it (owner, 2026-11-26, N36), and no history, editors or commands: history stays in
DataRun's revision journal.
Decisions are engineering (2026-11-25) unless marked. Counts come from a throwaway spike on a production clone
(November 2026).

## 1. Tables

| Table | One record per | Key | Order | Written |
| --- | --- | --- | --- | --- |
| `feed.submission` | submission, live or deleted | `id` | `position` | rewritten in place at each change, with a new position |
| `feed.submission_row` | row ever published in a submission's current record | (`submission_id`, `id`) | `position` | rewritten in place when it changes, with a new position |
| `feed.form_field` | field placement per form version | none; unique on (`form_version_id`, `section_id`, `field_id`) | — | rewritten whole, in one transaction (§6) |
| `feed.form_section` | section per form version | (`form_version_id`, `section_id`) | — | rewritten whole, in one transaction (§6) |
| `feed.freshness` | feed (one record: `submissions`) | `feed` | — | updated in place by the publisher (§7) |

Each table holds one record per key, its current one, so a reader reads the current state directly, or what changed
since a position (§8). Column types are PostgreSQL's; columns are read by name, and their order is not part of the
contract.

## 2. `feed.submission`

| Column | Type | Null | Meaning |
| --- | --- | --- | --- |
| `position` | bigint | no | The feed's order (§8) |
| `id` | text | no | The submission's id, `public.data_submission.id` |
| `version` | bigint | no | The submission's version (revision number) this record shows |
| `deleted` | boolean | no | True when the submission is deleted; the record keeps its last values (§9) |
| `form_id` | text | no | `public.data_template.id` |
| `form_version_id` | text | yes | The pinned form version, `public.data_template_version.id`; never null today |
| `activity_id` | text | no | The placement's activity, `public.activity.id` (decision A3, owner N46) |
| `subject_type` | text | yes | What the submission is about, by type (an open list): `ORG_UNIT` for all of today's data; null when its stored org unit names none |
| `subject_id` | text | yes | The subject's id in the table its type names: for `ORG_UNIT`, `public.org_unit.id`, which is also the place |
| `assignment_id` | text | yes | The assignment the work was done under, `public.assignment.id`; null when it names none |
| `team_id` | text | yes | That assignment's team, `public.team.id`, read from the assignment at publication; the team the submission stores is not read (decision A3). A dimension, null without an assignment |
| `created_by_user_id` | text | yes | The creator, the user who first sent the submission: the creator's user id as stored on the submission, `public.app_user.id`, named as decision A3's store names it, beside `created_at`. Null when none is stored: the 8,018 submissions migrated from MongoDB (owner N42), and any whose login named no single user when the stored id was filled. Not an editor: who changed a submission is not published |
| `created_at` | timestamptz | no | When DataRun stored the submission (`created_date`, UTC): an upload's receipt, a go-live release's time, a split-off's time. For the last two it is not the first receipt |
| `entered_start_at`, `entered_end_at` | timestamptz | yes | The phone's start and end of filling the form |
| `changed_at` | timestamptz | no | When the change this record shows was recorded. Never an order to read by: it follows the writer's start, not commit order, and reading by it missed 54 of 521 changed submissions in the spike |
| `published_at` | timestamptz | no | When this record was written |
| `field_values` | jsonb | no | Top-level values: `{"<field id>": value}`, references as ids (§4) |
| `unmapped_values` | jsonb | yes | Top-level values no field keys: `{"<data path>": value}` |
| `unresolved_values` | jsonb | yes | Top-level reference values that name nothing, whole: `{"<field id>": value}` (§4); null when none |

## 3. `feed.submission_row`

| Column | Type | Null | Meaning |
| --- | --- | --- | --- |
| `position` | bigint | no | The feed's order, from the same sequence as `submission` |
| `submission_id` | text | no | The submission |
| `id` | text | no | The row id: its stored id as text, or a derived id (§5). Unique within its submission only: a split moves rows to a new submission with their ids, and a phone can copy rows |
| `id_origin` | text | no | `STORED` or `DERIVED` (an open list). Derived when the row has no stored id or an empty one, or when its id, stored or derived, is already taken by a row earlier in walk order (`DUPLICATE_ID`, §5). A derived id follows the row's place, so it changes when an earlier sibling is removed, until a change of submission review stores it (§5) |
| `parent_row_id` | text | yes | The parent row, for a nested row; null at the first level |
| `section_id` | text | no | The repeating section (`form_section.section_id`) |
| `row_index` | integer | no | The row's 1-based place among its siblings |
| `deleted` | boolean | no | True when the row is no longer in its submission's current state (removed by an edit, split into another submission, or replaced by a re-send that changed row ids), or when its submission is deleted |
| `changed_in_version` | bigint | no | The submission's version when this record last changed |
| `published_at` | timestamptz | no | When this record was written |
| `field_values` | jsonb | no | `{"<field id>": value}`, references as ids (§4) |
| `unmapped_values` | jsonb | yes | `{"<path inside the row>": value}` |
| `unresolved_values` | jsonb | yes | The row's reference values that name nothing, whole: `{"<field id>": value}` (§4); null when none |

## 4. Values

- **As stored, whole, never cut,** but references. Numbers stay numbers, exact; `""` and `[]` stay as sent, but an
  empty text in a reference field (below). An absent key means no value: nulls are not published.
- **References are published as ids** (owner N37): DataRun owns them, so a reader reads ids, never codes, labels or
  uids. Ids as their tables store them (§5):
  - a single-select: the option whose code it is, in the field's option set of the pinned version, else in the
    field's sets of the form's other versions, newest first;
  - a multi-select: an array of option ids, each element by code, else by name (the option's own name, or a translation
    whose property is `name`, in any case and any locale, as tall reads them; never a description), ignoring case and
    surrounding spaces, else by code ignoring case and surrounding spaces when that names one option, in the field's
    set: the pinned version's, else the set of the version that resolved the value. Each option id is published once, in
    the order of its first element: the same option written as "yes", " YES " and "oui" is one selection. Labels are
    stored today, and unambiguous within each set (investigation §13, D5b, D5c). On the staging clone (2026-12-01, live
    submissions): 27,894 elements name an option by code and 85,383 by label; the rule by code ignoring case adds none
    today; 17 elements (3 distinct) name nothing and stay unresolved;
  - a team, an org unit, an activity, a list entry: its id, whether stored by uid or by id;
  - a username: the user's id, the user with exactly that login, else the one user whose login matches it ignoring
    case. A value that names no user, of any shape, is kept apart as the marker `"LOGIN_WITHHELD"` in place of its
    text, and so is an unmapped value whose field is a username (below), so no login text a username field holds is
    published. A value at a path no form version defines has no known type, and is kept as stored;
  - an entity: no target is defined, so every value is kept apart in `unresolved_values`, never published as an id.

  No field of type activity, username or entity exists in any form version, so no such value is stored (staging
  clone of 2026-11-26, 66,772 submissions, measured 2026-11-27).

  **References resolve when a record is published,** against the tables as they stand then. A later change to an
  option set, a team or a list entry does not rewrite records already published; a republication (§11), or the
  submission's next change, resolves them again.

  A live option is named before a deleted one, and a lone deleted option still is. Nothing is dropped: a value that
  names nothing, or names several, stays whole in the container's `unresolved_values`, under its field id (a
  username's as its marker). That includes a value of another shape. A multi-select keeps its resolved ids in
  `field_values`, and its elements that name nothing, in stored order, in `unresolved_values` under the same field id.
  Each such value counts as the normalization flag `REFERENCE_UNRESOLVED`. **An empty text is no answer,** not a
  broken reference (engineering, 2026-11-27): a reference value, or a multi-select's element, that is `""` is
  published as no value and not counted. Other value types are published as stored.
- **Keyed by field id** inside each container (the top level, or one row), at most once per container. The server
  should refuse a form version that places one data element twice in one container.
- **Normalized** by the submission normalizer: resolved against the submission's pinned form version, then against the
  form's other versions by the shape of the stored value. A value no field keys goes to `unmapped_values`, whole, at
  its path, and is never dropped (engineering default, open to the owner): mostly values at paths no version defines
  (`PATH_NOT_IN_FORM`; about 5,900 values in two forms today), also a second value for a field that already has one
  (`FIELD_ALREADY_HAS_VALUE`). A stored document that is not a JSON object is kept whole under the empty path `""`.
  Where the field is known (a second value, or a field whose data element no longer exists) and is a username, the
  value is published as the marker `"LOGIN_WITHHELD"`, never as its login; a value at a path no version defines has
  no known type, and is published as stored.
- **Never a failure on data.** The normalizer flags what it meets and counts the flags per submission; the publisher
  never fails a change because of the data. The flag counts are server monitoring, reported for reference by
  integrity check 12 (§8) and as a metric, not part of the feed: a reader already sees `unmapped_values` and
  `unresolved_values`. A count column would be an additive change if reporting ever needs one (engineering,
  2026-11-25).
- **Types are the phone's:** the server does not check uploaded values (submission review checks its own edits).
  Cast by the dictionary's `value_type`, guarding against a stray type (none today).
- **Labels are not in the feed yet.** Option labels, names and translations are in their own tables, joined by the
  published ids (owner, 2026-11-25). A later additive change publishes them as dimension tables in schema `feed`; the
  reader role never reads `public` (engineering, 2026-12-01).

## 5. Ids

- **Opaque text: never parse them.** Ids are published exactly as stored: ULID text, and 24-character hexadecimal
  legacy ids on some forms. Any move to UUIDv7 happens once, everywhere (engineering; owner, 2026-11-27). Every id
  equals the `id` column of the `public` table it names, so a reader joins DataRun's tables by text.
- **No uid.** A uid is an alias for installed phones (owner, 2026-11-26). A report that still needs a submission's uid
  during the transition reads it from `public.data_submission (id, uid)`, outside the feed.
- **Derived ids** are the lower-case text of a UUID version 5 in the namespace `4b1aa021-0abd-532b-88b8-f71a9078093d`
  (the version 5 UUID of the URL `https://datarun/feed/v1`), over a name that joins stored id texts and paths with
  `|`:
  - a section: `<form id>|section|<section path>`. Form definitions carry no usable section id (145 of 717 section
    objects have none, and 21 of 62 repeating-section paths changed id across versions), so a renamed section gets a
    new id;
  - a row with no stored id, or an empty one: `<submission id>|<section path>|<parent row id, or nothing>|<row index>`;
  - a row whose id, stored or derived, is already taken by an earlier row of the submission (`DUPLICATE_ID`): first
    the name above, then the same name followed by `|<attempt>`, from 2 up, until the id is free.

  A section path is the stored keys from the root to the section, joined by dots. The parent row id is that row's own
  id, stored or derived. The row index is the row's 1-based place in its array.

  **Row ids are stored by submission review's changes that write the document** (engineering, 2026-11-25). An edit,
  a split or an accept stores, in the same revision, the id the feed already shows in each row lacking a unique
  stored id, the `|<attempt>` ids included, and `id_origin` turns `STORED` with the same value. A server-side change
  never changes a row id. Move, delete and restore write no document and store nothing; derived ids depend on
  neither placement nor deletion. A phone upload that applies still replaces the document, as today: apps from 6.0
  send their rows' ids, and the legacy route mints ids for rows sent without them (§9).

  **Earlier** means walk order: depth first from the document's root; each object's keys in `String.compareTo`
  order (by UTF-16 code unit); each array in stored order; a row before its nested rows. The walk reads the stored
  document as PostgreSQL prints it: arrays keep their stored order, and object keys, which come in jsonb's own
  order, are sorted again by the walk, so jsonb's key order never changes an id.

## 6. The dictionary

### `feed.form_field`

One record per field placement per form version. Unique on (`form_version_id`, `section_id`, `field_id`), nulls not
distinct, which matters only for `section_id`.

| Column | Type | Null | Meaning |
| --- | --- | --- | --- |
| `form_id` | text | no | `public.data_template.id` |
| `form_version_id` | text | no | `public.data_template_version.id` |
| `form_version_number` | integer | no | The version's number |
| `field_id` | text | no | `public.data_element.id` |
| `section_id` | text | yes | The section that holds the field (`form_section.section_id`); null for a field outside every section |
| `repeat_section_id` | text | yes | The repeating section whose rows hold the field's values; null when they are in `submission.field_values` |
| `name` | text | no | The field's name in this version |
| `label` | jsonb | yes | Labels by locale |
| `value_type` | text | yes | The value type as defined; null when the definition gives none |
| `option_set_id` | text | yes | `public.option_set.id` |
| `mandatory` | boolean | yes | As defined; null when the definition does not say |
| `sort_order` | integer | yes | Its place among its siblings, as defined |
| `published_at` | timestamptz | no | When this record was written |

Only fields the submission normalizer resolves are published (engineering, 2026-11-25). A field whose data element
no longer exists, or a definition without a data element or a name, has no record; its values are already published
as unmapped values under their data path.

### `feed.form_section`

One record per section per form version; key (`form_version_id`, `section_id`).

| Column | Type | Null | Meaning |
| --- | --- | --- | --- |
| `form_id` | text | no | `public.data_template.id` |
| `form_version_id` | text | no | `public.data_template_version.id` |
| `form_version_number` | integer | no | The version's number |
| `section_id` | text | no | The section's derived id (§5) |
| `parent_section_id` | text | yes | The section that holds it; null for a section outside every other |
| `name` | text | yes | The section's name in this version |
| `label` | jsonb | yes | Labels by locale |
| `repeatable` | boolean | no | Whether its data are rows; false when the definition does not say |
| `sort_order` | integer | yes | Its place among its siblings, as defined |
| `published_at` | timestamptz | no | When this record was written |

- **Small** (about 5,000 placements and sections), so it carries no position: it is rewritten whole, and a rewritten
  or deleted form version needs no deleted records. The server rewrites it in one transaction, at start and whenever
  a version is published or changed, so one read sees one dictionary whole; read both tables in one transaction to
  see them agree.
- **What it answers:** a field's name, type and option set in every version, and where its values sit. A field keeps
  its id through renames, type changes and moves (no field split by id in the spike, where tall splits 83 of 1,138).
  A field moved between the top level and a repeating section, or sitting in a renamed repeating section, changes
  wide table; the dictionary shows each case.

## 7. `feed.freshness`

One record, key `feed` = `submissions`, updated in place by the publisher, also when idle.

| Column | Type | Null | Meaning |
| --- | --- | --- | --- |
| `feed` | text | no | The feed's name and key: `submissions` (room for other feeds in the schema) |
| `last_position` | bigint | yes | The highest position published; null until the first record |
| `last_published_at` | timestamptz | yes | When the publisher last wrote a record; null until then |
| `last_changed_at` | timestamptz | yes | The newest `changed_at` published ("data as of", for reports); null until the first record |
| `backlog` | bigint | no | Changes recorded and still being processed whose version the feed does not hold yet; 0 when none. Changes made while the feed was off count in `unpublished` at the next reconcile |
| `oldest_unpublished_at` | timestamptz | yes | When the oldest change in `backlog` was recorded; null when none |
| `pending` | bigint | no | Changes whose feed part failed and wait for a retry; 0 when none |
| `oldest_pending_at` | timestamptz | yes | When the oldest pending change first failed; null when none |
| `dead` | bigint | no | The feed's own changes given up on: pending changes past the attempt cap, each kept with its reason code; 0 when none. Reconcile still publishes their submissions once the cause is fixed; before the first publication has completed, only those the feed holds |
| `unpublished` | bigint | yes | Submissions whose published version differed from the journal's head at the last reconcile; null until the first reconcile. Until the first publication has completed, they include every submission the feed lacks, which reconcile leaves to it |
| `last_reconciled_at` | timestamptz | yes | When reconcile last ran; null until then |
| `first_publication_completed_at` | timestamptz | yes | Null until the first publication has written every submission; reports built earlier are partial. Only the first publication sets it, and only from then on does reconcile publish the submissions the feed lacks |
| `checked_at` | timestamptz | no | When the publisher last wrote this record, also when idle |

Normalization flag counts are not in `freshness`; they are server monitoring (§4).

## 8. Order and delivery

1. **Ordering is enforced inside every feed-writing transaction.** Each takes `pg_advisory_xact_lock(<feed key>)`
   first, then reads the submission's head in the journal and the version the feed holds, then takes the next value
   of `feed.position_seq` (`CACHE 1`, so that two sessions cannot interleave cached values). Commits therefore happen
   in position order, even if two publishers ever run: the second waits for the first's commit and gets higher
   positions. A reader that has read up to position _p_ and next reads `position >= p` misses nothing (the spike: 0
   missed of 15,317 changed keys under concurrent late commits). Live changes, pending retries, reconcile batches and
   republication all take the lock. The ETL's run lock is not relied on: it is held on a separate connection, which
   can be lost while the run continues.
2. **At least once, inclusive from a position.** A reader keeps the last position it read and reads `position >= p`
   next: the records at _p_ come again, and a record rewritten since comes back with a new position. A reader that
   keeps its own copy keeps, per key, the record with the highest position. A reader of the current state needs no
   position at all: each table holds every key's current record.
3. **The newest record is current.** A key appears once in each table, rewritten with a new position at each change.
   Versions never go backwards: a revision at or below the version the feed holds is skipped. Republication writes
   the same version again, and skips a submission whose held version is newer than the head it read.
4. **Nothing stays unpublished.** The feed's writes share the ETL's per-row transaction, inside a savepoint: a feed
   failure rolls back only the feed part, tall and events still commit, and the submission waits in a retry list; a
   tall or events failure never holds back the feed, which commits whatever they do. Retries are capped; past the cap
   the change is marked dead with its reason code, counted in `freshness` and by integrity check 12, and the
   heartbeat stops (§12). The first publication writes every head, and reconcile repairs after it, never in its place
   (engineering, 2026-11-26). Once the first publication has completed, reconcile publishes every head the feed lacks
   or holds at another version: at start, at switch-on and nightly. That covers periods with the feed off, a rollback
   to a release without it, dead outbox rows and anything else. Before then, reconcile publishes no head the feed
   lacks: it counts them in `unpublished`, and still publishes the heads the feed holds at another version.
   **Integrity check 12** holds the feed to this. Its publication lines must read 0: a journal head not published at
   its version once the backlog is 0 (above 0 until the first publication has completed); a feed record without its
   submission; a live row of a deleted submission; a position used twice; a submission whose row records differ from
   its head; a pending change older than the freshness target; a dead change. The backlog and the normalization flag
   counts are reported for reference only.
5. **A split lands at once.** Submission review writes a split as one transaction with two revisions that name each
   other. When the publisher reaches either revision, it writes both submissions' heads in one feed transaction; the
   partner's own outbox row then finds its version held and is skipped. Because of the feed, no reader sees the moved
   rows under both submissions, or under neither.
6. **One transaction sees the tables agree.** The publisher writes a submission's record and its row records in one
   transaction, so a reader that reads both tables in one transaction (`REPEATABLE READ`) sees them agree. Read in
   separate transactions, a submission's record and its row records may show different versions until the next read.
   Readers join rows to live submissions (`NOT r.deleted AND NOT s.deleted`), so after a split a read caught between
   the two shows the moved rows either hidden or still under the source submission; never under both.
7. **Not guaranteed:** every intermediate version (a lagging publisher coalesces changes); a record for a row added and
   removed between two publications.

## 9. Deletes

- **Deletes are a column.** No record is removed: `deleted` is an ordinary column, which a reader filters
  (`NOT deleted`).
- **A deleted submission:** its record and every row record are rewritten with `deleted = true`, keeping the last
  values. A restore rewrites them with `deleted = false`.
- **A removed row,** or a row split into another submission: its record is rewritten with `deleted = true`. A re-send
  that replaces row ids (apps 5.2 and 5.3 send rows without ids, and the legacy route mints new ones) shows as old
  rows deleted and new rows added.
- **Nothing is physically deleted in version 1.** A later version may compact deleted records older than a stated
  window, announced first; never the newest record of a live key.

## 10. Evolution

- **Additive within version 1:** new nullable columns, new tables, new values in open lists (`id_origin`), new JSON
  keys (a new field simply appears). Readers select columns by name and ignore what they do not know.
- **A new column reaches existing records only when they are rewritten.** If it must be filled for every record, the
  release republishes everything at a quiet hour (positions move, so a reader by position meets the column; about
  3 GB of WAL per million submissions); otherwise old records hold null until they next change. The release notes say
  which.
- **New tables** are readable at once: at every start the server grants the configured reader role
  (`datarun.feed.reader-role`) `SELECT` on the tables of schema `feed`, and on future ones (`ALTER DEFAULT
  PRIVILEGES`), and revokes every other non-owner grantee. When the setting is empty or names no existing role, it
  changes nothing and logs a warning.
- **Widening a type** is allowed only when every value reads the same: `integer` to `bigint`, `varchar(n)` to `text`.
  Any other change of type is breaking.
- **Deprecating a column:** announced with a date and kept populated until a `feed_v2` replaces it; a name is never
  reused for another meaning.
- **Breaking:** renaming, removing or retyping a column; changing a key, the meaning of `position` or an id recipe. A
  breaking change publishes a schema `feed_v2` beside `feed` for one campaign or 90 days, whichever is longer, with a
  dated notice, so reports move over one at a time.
- **Form changes are not contract changes.** A column for the true first receipt can be added once every path stores
  it.

## 11. Replay and republication

- **A reader** that lost its place reads the tables again: every key's current record is there, so nothing needs
  replaying. A reader by position may also start again from position 0.
- **Server:** an admin-only action republishes a scope (all, one form, listed submissions) after a fix: the same
  versions, new positions, references resolved again (§4); readers do nothing.

## 12. Freshness

- **Target:** a committed change published within 2 minutes at p95 during a campaign peak. Basis: the ETL's lag is
  28 s at p95, and the publisher adds 1.4–5.7 ms of CPU per change.
- **Alerting:** the heartbeat is sent only while the oldest change in `backlog` and the oldest pending change are both
  younger than the target, and the feed has nothing dead. A stall, a failure that recurs on every retry, or a change
  past the attempt cap stops it, and GlitchTip alerts.
- **End to end** adds the reader's own cadence: a report built from the feed is as fresh as its last read, and shows
  `freshness.last_changed_at` as its "data as of". Only a need under about 5 minutes would change the design
  (engineering default, open to the owner).

## 13. Reading the feed

- **Who reads:** DataRun's reporting and analytics, with SQL, as the reader role (§10): `USAGE` on schema `feed` and
  `SELECT` on its tables, and nothing in `feed_ops`, `journal`, `api` or `submission_review`.
- **The current state:** read the tables directly, filtering `NOT deleted`. Read in one transaction to see a
  submission's record and its rows agree (§8).
- **What changed:** keep the last position read and read `position >= p` (a BRIN index on `position` serves it), then
  keep, per key, the record with the highest position (§8).
- **Values** are `jsonb`: read a field's value by its id with `->>` and cast it by the dictionary's `value_type`; a
  multi-select's array of option ids stays `jsonb`. One form's live submissions, one column per field:

```sql
SELECT s.id, s.version, s.team_id, s.subject_id, s.created_by_user_id, s.entered_end_at,
       (s.field_values ->> '<field id>')::numeric AS <field name>,   -- one line per field
       s.field_values -> '<multi-select field id>' AS <field name>   -- an array of option ids
FROM feed.submission s
WHERE s.form_id = '<form id>' AND NOT s.deleted;
```

A repeating section's rows read `submission_row` by `section_id`, joined to live submissions:

```sql
SELECT r.submission_id, r.id, r.row_index, (r.field_values ->> '<field id>')::numeric AS <field name>
FROM feed.submission_row r
JOIN feed.submission s ON s.id = r.submission_id
WHERE r.section_id = '<section id>' AND NOT r.deleted AND NOT s.deleted;
```

## 14. What the feed replaces

*Superseded 2026-12-07: the feed is parked and replaces nothing (N63); the old analytics' exit is in the [exit
register](../../agent-context/legacy-seams.md#exit-register).*

- **For DataRun's reporting,** the feed replaces `analytics.tall_canonical`, `analytics.events` and `pivot.*` as the
  source of submission data; field resolution through `canonical_element` (the dictionary replaces it); removed-row
  filters and delete joins; and reading `data_submission` for values and placement.
- **Re-pointing keys:** the server publishes a crosswalk from `canonical_element_id` to `field_id`, with the form and
  the versions where it applies (`scripts/feed/crosswalk.sql`). Several canonical ids can map to one field (renames
  split today's keys); none maps to two.
- **`value_ref_uid` gives way to ids.** The feed publishes options, teams, org units and list entries as their ids
  (§4), so a report joins DataRun's tables by id and keeps no resolution rules of its own. What names nothing is in
  `unresolved_values`, whole.
- **Values a report sees for the first time:** unmapped values, submissions tall never projected, and values longer
  than 10,000 characters that tall cut; also removed rows gone, deletes marked, and fields no longer split by renames.
  The server provides a counts-only list before reports move.

## Rollout

*Superseded 2026-12-07: no phase is planned while the feed is parked (N63).*

Each step is decided by DataRun's own release management (owner, 2026-12-01): no step waits on an outside party.

### Phase B: publish the feed beside tall and events

**When:** once the feed's release is rehearsed on a production clone, which measures the first publication's time and
WAL and its resolution rates per reference type and field. Timing follows engineering readiness, not a campaign date
(owner, 2026-11-25).

- **Server:** deploy with the feed switched off, then switch it on. From then on the ETL writes tall, events and the
  feed for every change, and reconcile counts the submissions the feed lacks in `unpublished` without publishing them.
  At a quiet hour, on the owner's go, an operator starts the first publication (`/management/feedpublication`): it
  writes every submission's head in batches behind the live backlog, resumable from its mark (about half an hour of
  CPU and 3 GB of WAL per million submissions). Once it has written every head, `first_publication_completed_at` is
  set, the publication lines of integrity check 12 read 0, and from then on reconcile repairs the feed. The feed costs
  about 4.4 KB of WAL per change.
- **Reporting:** new reports are built on the feed. Feed versions of existing reports are built beside the old ones and
  compared through the server's comparison queries.
- **Keeps running:** tall, events and pivots.
- **Rollback:** before any report reads the feed, switch it off; drop schema `feed` only once nothing reads it. Once
  reports read it, switching it off stops them updating and dropping it removes their source, so the rollback is a
  pause; reconcile at switch-on catches up.

**Comparison queries** (server-provided, dated, counts only, `scripts/feed/comparison.sql`): per form and day, live
submissions in the feed against tall and against `data_submission`; live rows per repeating section against events;
values per field through the crosswalk; the first-time values of §14, counted one by one (still to add).

### Phase C: reporting moves onto the feed

- New reports build on the feed from the start: nothing to re-point.
- Existing reports are re-pointed one form at a time, with the crosswalk and the rules of §14, each once its counts
  agree. Not during a campaign peak.
- Submission review's gate B (clears and row removals) opens when DataRun's own derived data handles a removed or
  cleared value: the feed does; tall and events either apply removals in their loader or are retired first (owner,
  2026-12-01; [submission review's spec, §12](../submission-review/spec.md)). The split re-attribution stays (owner,
  2026-11-25).
- The server marks tall, events and pivots deprecated in its docs, and watches their scan counters until reads stop.
- **Rollback:** reports point back at tall and events, which are still maintained. Before `clearValue` and `removeRow`
  are switched on, that loses nothing. After that, tall and events keep the removed rows and cleared values of the
  submissions those operations touched, which the journal lists, unless their loader applies removals; a rollback
  then accepts those differences (engineering, 2026-11-25).

### Phase D: retire tall, events and pivots

**When:** once DataRun's reporting no longer reads them, on DataRun's schedule (owner, 2026-12-01). The rollback
margin is one campaign or 90 days (engineering default; open to the owner). Each step is its own release:

1. pivots: the feature, its manifest and its views;
2. the ETL stops writing tall and events, and the feed is its only output;
3. a final dump, then tall and events are dropped;
4. the outbox stops copying the submission's form data into its `payload`, and its retention is decided.

**Rollback:** none after step 3, except the dump.

## Open

- **Phase D (owner):** whether tall, events and pivots may retire without the rollback margin, and whether a final
  dump may be their only archive.

## Revisions

- 2026-11-26: freshness counts only the feed's own state.
- 2026-11-26: reconcile repairs after the first publication, never in its place. Until the first publication has
  completed, reconcile publishes no submission the feed lacks and counts them in `unpublished`; only the first
  publication sets `first_publication_completed_at` (engineering).
- 2026-11-27, before the first publication (owner N36, N37, N42, N46): placement after decision A3 (`activity_id`
  required; `subject_type` and `subject_id`, `assignment_id`, and the assignment's `team_id`, nullable; no
  `org_unit_id`); `created_by_user_id`; references as ids, with `unresolved_values` on both submission tables. Ids
  stay as stored. Rules for activities, usernames and entities, which no form uses yet (engineering).
- 2026-11-27, the revision's review (engineering): a username that names no user is kept apart as a marker, never as
  its login; an empty text in a reference field is no answer; a multi-select element may name an option by its code
  ignoring case and surrounding spaces; references resolve at publication and again at republication.
- 2026-12-01, DataRun's own terms (owner, 2026-12-01: the feed is DataRun's own current-state read model; an outside
  copy never sets its contract): tables ordered by `position` in place of an outside tool's streams and cursor;
  PostgreSQL types; delivery as DataRun guarantees it; deletes as a column; reading with SQL (§13) in place of an
  outside tool's settings; what the feed replaces for DataRun's reporting (§14) in place of an outside handoff; and the
  rollout's steps decided by DataRun's release management, without the measurement of an outside copy's gap. The
  creator is described as stored on the submission.
- 2026-12-01, decided (engineering, the plan's item 0i), and no longer open: the reader role (unset until DataRun has a
  reporting role) and its grants, the inclusive bound of §8, the first publication's operator tooling, and freshness
  with the heartbeat are kept as they are. Names and labels for reports come as dimension tables the feed publishes,
  in a later additive change, so the feed stays DataRun's only published interface; the reader role never reads
  `public`.
