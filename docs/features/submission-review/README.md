# Submission review

Status: build step 2 is released: the submission lock, and conflict detection behind its switch, since 6.5.7; the
deleted-copy rule and the exact read of the stored document since 6.5.8. Switched on, detection passed a live check on
staging on 2026-11-27. Steps 3 to 7 are designed, not built; step 3 was designed again on 2026-12-03. The v2
conventions it uses are on `develop`
([api-v2.md](../../agent-context/api-v2.md)), and the revision journal that records its changes is in production
since 6.5.6.

**Superseded in part, 2026-12-07** (N63): its steps follow the [approved
sequence](../submissions/README.md#the-sequence), each designed again before it is built. Search reads the journal's
heads after step C, not the feed, which is parked; the details are in [spec.md](spec.md)'s first note.

Submission review is how operations search, check and change the submissions of any form after phones send them:
search, view, history and notes; edits with a required reason; moves and splits; delete and restore; and the
conflicts that arise when a phone sends a changed copy after a change on the server. Every change becomes a new
revision with who, when and why. The admin's tools use the v2 API first; a screen for operations follows (owner,
2026-11-25).

## Files

| File | Role |
| --- | --- |
| [CONTEXT.md](CONTEXT.md) | The glossary: the words this feature uses, their API spellings, and the words it avoids. New code and docs use these words. |
| [spec.md](spec.md) | The specification: review cases, constraints, requirements, capabilities, move and split, invariants, concurrency, conflicts, permissions, API conventions, and the use of the journal and the feed. |

Related: [submissions](../submissions/README.md), the journal and the approved sequence; the [submission
feed](../submission-feed/README.md), parked since 2026-12-07 (N63); [access scope](../access-scope/CONTEXT.md), which
says who reviews an activity (its role lines superseded 2026-12-08, N69, pending the access design note); and the
revision journal in [active-production-interface.md](../../agent-context/active-production-interface.md).

There are no ADRs. An ADR records only what a spike settled (engineering rule), and this feature has no spike: its
risks are tested as invariants (spec §5), and search is measured at scale in build step 6.

## Build order

What each step proves is in [spec.md §12](spec.md#12-build-order-and-activation).

*Superseded 2026-12-07 (N63): the order is the [approved sequence](../submissions/README.md#the-sequence). Reading comes
after R1, search and changes after step C; step 1's write direction and step 3's feed prerequisites are not built.*
*Revised 2026-12-08 (engineering, the design sweep's decision 1): reading comes after step C too, beside search.*

0. The revision journal in production (6.5.6) and the v2 foundation (done).
1. The submission normalizer, which reads stored submissions by row id and field id with typed values (on
   `develop`), and the write direction back to stored places.
2. Upload-path safety, in its own release: the submission lock first; conflict detection shipped switched off; the
   ETL's split re-attribution.
3. Reading: first four prerequisites (two feed changes before its first publication, one published-state builder,
   cursors without a query binding); then reviewer role lines and the access check, search on the feed's tables, view,
   history, the form dictionary, notes.
4. Changes inside one submission: edits, delete and restore, conflict decisions, validation, dry run, the journal
   changeset.
5. Move and split.
6. A scaled search measurement.
7. After activation: the v1 admin delete retired.

## Activation

Deployment and activation are separate. Nothing is on by default, and each gate is switched on at the owner's go.

*Gate A's search condition and gate B's condition are decided again in their steps' design notes (2026-12-07, N63):
the feed is parked, and the old analytics never shape the core.*

| Gate | Turns on | When |
| --- | --- | --- |
| First | Conflict detection | Before any change; users see nothing new |
| A | Search, view, history, notes; `setValue`, `setEntry`, `restoreRow`, move, split, delete, restore, conflict decisions | With the capability; split once the ETL's split re-attribution is in production; search once the feed is on and its first publication complete ([spec §12](spec.md#12-build-order-and-activation)) |
| B | `clearValue`, `removeRow` | Server-wide, when DataRun's own derived data handles a removed or cleared value: the feed does; tall and events either apply removals in their loader or are retired first ([spec §12](spec.md#12-build-order-and-activation)) |
| Then | The v1 admin delete retired | Once `:delete` is on and the logs show its callers have moved |

## Not built, by decision (owner, 2026-11-25)

- Review status, or any approval workflow. Marks can be added later as data (spec §3.4).
- Moving rows into an existing submission. A split makes a new one.
- A feedback workflow. Feedback is plain notes.

## Later, by need

Marks as data; `addRow`; creating a submission through the API; reviewers limited to an area, on decision B's lines;
more search filters; the operations screen, with its browser login.
