# Current Work

Updated: 2026-12-08

Purpose: accepted server work only. This file is not code, API, architecture,
or deployment authority.

## Now

- ITN 2026 campaign on server 6.5.10 and app 6.1.2, with the household lists
  loaded in production (see `reference-boundary.md`). Its start is not set yet
  and keeps moving (owner, 2026-12-06, N58). A campaign-wide go-live rule holds
  every upload until operations set the real start; operations own the
  campaign's dates, districts and forms. Field fixes may still ship during the
  campaign, each through the staging rehearsal first. Shared status:
  [DataRun API #34](https://github.com/DataRun-ye/data-run-api/issues/34).
- Submissions: the owner approved the design and its sequence on 2026-12-07,
  on the condition that each step's contract, separation and shape is designed
  and reviewed before it is built (N63). The direction, what a revision
  records, and the sequence: [submissions](../features/submissions/README.md).
  Released so far: `completed-work.md`, 6.5.4 to 6.5.10. On `develop`, not
  released (`555c7d76`): one head reader in the journal; the old ETL reads
  heads; the assignment guard counts any submission ever made under it, from
  the journal.

  Next, in the approved order, each step's design note first:
  - this docs pass, with the exit register in `legacy-seams.md`; then the
    debt store, rules D1 to D4 ([module-map.md](module-map.md),
    `src/test/resources/archunit-debt/`): the dependencies across modules
    and on the generic object model can only shrink;
  - the journal's design note: its shape and API, reviewed before the spike
    (engineering direction, N64 and N65; see the submissions home);
  - one throwaway spike on staging's data: what a revision records per A3
    and the identity record, the write appending first with its upload
    latency, the canonical format and rows, a field's stable identity, legacy
    data that doesn't map, search on real shapes. Its results become the build
    plan;
  - the v1 submission reads retire (owner, 2026-12-06, N61): `/objects`
    answers an empty page to everyone, and the other four reads are removed;
  - then R1, R2, step C, search with submission review's reading beside it
    (view, history, notes; moved after C on 2026-12-08, the design sweep's
    decision 1; its role lines superseded, N69, pending the access design
    note), submission review's changes, and R3, as the sequence orders them.

  The feed is parked: built, switched off, never published. Whether it returns
  or retires waits on the owner's answer about DataRun's reports. The old
  analytics (tall, events, pivots) and the outbox never shape the core; their
  exit is in the exit register (`legacy-seams.md`). Pivots stay admin-only and
  on request.
- The sync contract between phones and the server: its own track, not designed
  (owner, 2026-12-07, N63: "still ideas and a draft, it really need a deeper
  thought and design... following established widely known strategies in
  similar cases, in a similar architecture"). Bounded by decision B (the
  option the owner chose, 2026-12-01, N51: "then a it is"; the consequence
  the spike measured for it, not his words: offline work is judged by the
  dated place map) and N49's
  concern 3 (owner, 2026-11-30: a uniform work interface at the phone
  boundary). The mobile repository's local work projection comes first; the
  server's work interface is designed after it, with that model as input
  (owner, 2026-12-07). #38 holds the measured facts; its design home is created
  when its design note starts.
- Held-upload releases follow the runbook in `active-production-interface.md`. Repeat while `runAgain`; call once
  more when only `changed` is left. Use the default limit of 200 per call.
- Access (#46) and the submission lifecycle (#47) are framed for the
  access-scope work, whose target model is `docs/features/access-scope/`
  (decision B, owner, 2026-12-01, N51). 6.5.5 bounded the admin's generic submission lists and
  made the single-submission read admin-only; submission review's scoped read
  replaces the remaining generic submission reads.
- Go-live and held uploads (#42): the first slice, admin API only, shipped in
  6.5.0. Instead of an admin screen: a way to release held uploads (owner,
  2026-12-03, N55), the activity's reviewers' to decide (owner, 2026-12-06,
  N58(2): "releasing them can be the reviewer's for now"), over v2
  (engineering's answer to N55). The
  held uploads themselves become part of the submission's own stream, a
  direction for the journal's design note (N65; engineering direction, see
  the submissions home). Still listed in #42: a phone indicator, a closing
  time, and holding data stored before a go-live existed.
- Server additions, scheduled by need rather than by the campaign: retire
  Reference entries instead of deleting them (the phone list serves active
  entries only); a per-field "allow Add new" setting next to
  `ScannedCodeProperties`. Backlog: #39.
- Define the product-policy cutover for same-UID submission mutation,
  synchronized edit/delete, and conflict behavior. The released app currently
  creates and idempotently retries submissions; compatibility reachability is
  not authority to invent a broader lifecycle.

Endpoint removal candidates are assessed in
`active-production-interface.md` and remain registered until the user
explicitly confirms them.

## Next

- Close the named access compatibility exits after their endpoint/client
  decisions: inherited-route gating, the four generic group/set filters,
  duplicated mobile `formPermissions`, V1 profile legacy fields, user-group
  CRUD/schema, and role/privilege/ACL schema residue.
- After source ownership settles, reconcile the full Liquibase chain in one
  bounded pass before schema contraction. Prove clean replay and
  production-clone upgrade, then classify obsolete analytics, ETL, option, and
  projection changelogs without mixing in table drops.
- After the production path and staging boundary are stable, keep one concise
  deployment playbook covering verification, image publication, staging smoke,
  production promotion, health checks, and rollback.
- Finish consolidating JWT/token ownership. Refresh-token rotation now has one
  owner in `TokenService` and one failure status (`401`), proven by
  `TokenServiceTest`, `CustomJwtAuthenticationConverterTest`, and
  `ExceptionTranslatorIT`. Server login and mobile offline re-entry are still
  unconsolidated; keep one active signing-secret owner and one intentional
  lifetime policy.

## Maintenance

- Keep only accepted open work.
- Remove closed work and add one factual line to `completed-work.md` when
  useful.
- Do not copy issue checklists or speculative backlog into this file.
