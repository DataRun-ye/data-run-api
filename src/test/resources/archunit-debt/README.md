# Architectural Debt

Every line here is architectural debt to remove. Nothing here is approved design. Never add a line; a change may only
remove lines. Nothing authorises a new line, neither a design note nor a decision.

These files are ArchUnit's record of `ModuleBoundariesTest`'s debt rules (D1 to D4): `stored.rules` names each rule's
file, and each file holds one violation per line. A new violation fails the build, and so does a line whose violation
is gone, until the line is removed. An agent never adds an exception on its own: when a change needs one, it stops and
reports. A reviewed design note or decision under `docs/` may authorise an exception entry in the test, with its exit,
and never a line here. The rules, the steps that retire each group of lines, and how to remove a line are in
`docs/agent-context/module-map.md`.
