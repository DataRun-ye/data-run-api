# Submission feed

**Status (2026-12-07): PARKED, history only.** Built to contract version 1 and switched off; never published. The
design the owner approved on 2026-12-07 (N63) parks it: reads start on the journal, a read model comes only on measured
need, and search reads the journal's heads (measured, step M). It no longer replaces tall, events and pivots: those
stay until the owner is certain, and never shape the core (owner, N58(4); N63). Whether the feed returns or retires
waits on the owner's answer about DataRun's reports. The current direction:
[submissions](../submissions/README.md).

Earlier status (2026-12-01): BUILT, SWITCHED OFF. The feed is built to contract version 1, proposed and reviewed on
2026-11-25, revised before its first publication on 2026-11-27 (placement after decision A3, the creator, and
reference values as ids), and written in DataRun's own terms on 2026-12-01. It stays off (activation switch
`submission-feed`) until phase B of its rollout, when it is switched on and its first publication runs, on the owner's
go. What is built: [Built](#built).

The submission feed is DataRun's own current-state read model of submissions, for DataRun's reporting and analytics
(owner, 2026-12-01): one record per submission and one per row, keyed by ids, in their own database schema, `feed`.
One publisher inside DataRun writes it in commit order. Reporting reads it with SQL: the current state directly, or
what changed since a position. It replaces tall, events and pivots, which retire on DataRun's own schedule (owner,
2026-12-01; superseded 2026-12-07, see the status above).

## Why

- A read by position misses no change, since positions follow commit order. A read by change time, such as
  `data_submission`'s `updated_at`, can miss a change that commits late (the spike: 54 of 521 by `changed_at`).
- tall and events never remove a value or a row, cut long values, and split a field's values when it is renamed. The
  feed shows removals as deleted records and keys values by field id.
- Reporting reads the current state (owner, 2026-11-25). History stays in DataRun's journal: the feed publishes the
  creator, who first sent the submission (owner, 2026-11-26, N36), and no editors and no commands.
- DataRun owns its model: the feed is the only interface through which DataRun publishes data, and it is not shaped
  for any outside tool (owner, 2026-12-01).

## Built

Switched off until phase B. The code is in `src/main/java/org/nmcpye/datarun/submission/feed` and `scripts/feed`.

- Schemas `feed` and `feed_ops`, with the five tables of contract version 1 and one position sequence for both
  submission tables; the reader role's grants, which converge at every start.
- The dictionary, rewritten at start and whenever a form definition changes.
- The publisher. The ETL hands it each change, which it publishes in a savepoint of the transaction the ETL applies
  that change in, so a feed failure never rolls back tall or events. Each record carries its placement after decision
  A3 (the activity; the subject, today the org unit; the assignment and its team, read at publication), its creator by
  user id, and its reference values as ids, with what names nothing kept apart in unresolved values. A failed change
  is pending and is retried after the live backlog, until the attempt cap leaves it dead. Reconcile runs at start,
  which is also switch-on, and nightly; until the first publication has completed, it publishes no head the feed
  lacks and only counts them.
  Freshness counts what waits, and the heartbeat stops while the feed is behind its target or has a dead change.
- First publication and republishing a scope, started at the admin route `/management/feedpublication`
  ([active-production-interface.md](../../agent-context/active-production-interface.md)).
- Integrity check 12, which holds the feed to its contract; the agreement harness (`scripts/feed/agreement.sh`); the
  comparison queries and the crosswalk (`scripts/feed/comparison.sql`, `scripts/feed/crosswalk.sql`).

Reading the team from the assignment relies on the guard that keeps a used assignment's team, org unit and activity
fixed (`E1124`), merged for 6.5.9.

Still to come: the first publication at phase B, after a rehearsal on a production clone; and the comparison queries'
count of the values a report sees for the first time ([contract.md, 14](contract.md#14-what-the-feed-replaces)).

## Files

| File | Role |
| --- | --- |
| [CONTEXT.md](CONTEXT.md) | The glossary: the feed's words, consistent with submission review's where they share one, the words it avoids, and the words reviewed for DataRun's own terms. |
| [contract.md](contract.md) | The contract, version 1: tables, columns, values, ids, order and delivery, deletes, evolution, freshness, reading the feed, what it replaces, and the rollout. |

Related: [submission review](../submission-review/README.md), whose changes reach reporting through the feed and
whose clears and row removals wait for gate B; the revision journal, the outbox and the ETL in
[active-production-interface.md](../../agent-context/active-production-interface.md).

There is no ADR yet: the feed's build adds one for its shape, from its spike's evidence.

## Rollout, in short

*Superseded 2026-12-07: no phase is planned while the feed is parked (N63); the old analytics leave separately, on the
owner's certainty (the [exit register](../../agent-context/legacy-seams.md#exit-register)).*

Phase B publishes the feed beside tall and events; phase C moves DataRun's reporting onto it; phase D retires tall,
events and pivots. DataRun's release management decides each step. Details: [contract.md, Rollout](contract.md#rollout).

## Open

*Superseded 2026-12-07: phase D no longer arises while the feed is parked.*

- Phase D (owner): whether tall, events and pivots may retire without a rollback margin of one campaign or 90 days,
  and whether a final dump may be their only archive.

Decided on 2026-12-01 (engineering; [contract.md, Revisions](contract.md#revisions)): the reader role, the inclusive
bound, the first publication's operator tooling, and freshness with the heartbeat are kept; names and labels come as
dimension tables the feed publishes, in a later additive change, and the reader role never reads `public`.
