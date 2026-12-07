# Architectural Debt

Every line here is architectural debt to remove. Nothing here is approved design. Never add a line; a change may only
remove lines.

These files are ArchUnit's record of `ModuleBoundariesTest`'s debt rules (D1 to D4): `stored.rules` names each rule's
file, and each file holds one violation per line. A new violation fails the build, and so does a line whose violation
is gone, until the line is removed. An agent never adds debt or an exception on its own: when a change needs one, it
stops and reports, or the change's reviewed design note authorises it with its exit. The rules, the steps that retire
each group of lines, and how to remove a line are in `docs/agent-context/module-map.md`.
