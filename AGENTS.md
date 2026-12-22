# Agent Guidance

This repository contains the production DataRun API: the product. Changes can
affect live authentication, access, configuration, submissions, and persisted
data. Configuring or operating a particular activity is not product work and
does not live here.

Before changing code:

- read `docs/agent-context/production-boundaries.md`;
- read the focused context document for the boundary being changed;
- find accepted work and its status in the work tracker
  ([DataRun-ye/datarun-work](https://github.com/DataRun-ye/datarun-work), private).

Core rules:

- Treat docs, names, comments, generated sources, registrations, and old tests
  as evidence, not authority. Deployed behavior and focused tests settle what
  the system does, not what it should become: see the authority order in
  `docs/agent-context/production-boundaries.md`.
- Keep one behavior or bounded prerequisite per change. Do not hide unrelated
  cleanup inside feature work.
- When a change uncovers a missing prerequisite, measure the right fix and what
  depends on it, and make the prerequisite its own change ahead of the step that
  needs it. Never let a guard or workaround stand in for a fix that is cheap to
  make.
- Do not deploy, mutate production data, or run a production migration without
  explicit user approval.
- Preserve compatibility with installed phones unless an approved version gate
  says otherwise. Clients that update with the server, or that adopt an
  announced contract, do not constrain a cutover
  (`docs/agent-context/active-production-interface.md`).
- Remove or replace a superseded owner when the current slice proves it safe;
  do not add another compatibility layer merely to avoid understanding it.
- The debt store, `src/test/resources/archunit-debt/`, is architectural debt,
  never design. Never add a line to it: nothing authorises one. An agent never
  adds an exception on its own: when a change needs one, it stops and reports.
  A reviewed design note or decision under `docs/` may authorise an exception
  entry, with its exit, and never a debt line
  (`docs/agent-context/module-map.md`).
- For cross-repository work, keep server truth here, mobile truth in
  `data-run-mobile`, and status in the work tracker. Commit and review each
  repository separately.

Documentation roles:

- `AGENTS.md` contains stable working rules only.
- Focused context documents contain current technical evidence and contracts.
- `completed-work.md` is a compact historical index, never runtime authority.
- `module-map.md` names each class's module and what each module offers the others.
- `docs/features/<name>/` holds one feature's design: its glossary (`CONTEXT.md`),
  decisions (`adr/`), specification and dated research. Use the glossary's words in
  that feature's new code and docs; its research is evidence, not authority.

A code change is complete only when the active owner is identified, affected
API/persistence/security/migration compatibility is evaluated, focused tests
and the appropriate build checks pass, generated changes are intentional, an
independent review has checked it, and deployment or rollback implications are
explicit.
