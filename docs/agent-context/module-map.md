# Module Map

Role: the modules the code is divided into, named by concept, and what each offers the others

Status: LIVING

Every main class belongs to one module. The map refines the kinds in [legacy-seams.md](legacy-seams.md) by concept
and changes no class's kind: every retiring class is in the old analytics, every client contract in the web edge,
and every neutral class in shared infrastructure. Names follow the feature glossaries: form, place, entry, access
model. Package names are relative to `org.nmcpye.datarun`. The map is engineering's proposal, reviewed with step 0's
design (2026-12-07); class counts were read at `99a3df81`, after step 0's dead-code removals.

## The Modules

A row covers a package (`x`), a package with its subpackages (`x..`), or a class with its nested classes and its JPA
metamodel class. The most specific row wins: a class row first, then the longest package.

| Module | Today's code | Classes | API today: only what exists |
| --- | --- | --- | --- |
| **Submissions**, with the journal | `jpa.datasubmission..` (`revision` is the journal; `conflict` is conflict detection, called by the write path), `jpa.intake..`, `jpa.datasubmissionbatching..`, `submission.normalized..` | 79 | `SubmissionCommandService`, `SubmissionCommand` and its variants, `SubmissionActor`, `HeldDecisionResult`; `SubmissionHeadReader`, `AssignmentRevisionReader`; `CurrentSubmissionReader`, `SubmissionRecord`; `submission.normalized..` |
| **Forms** | `jpa.datatemplate..` except the six old-analytics classes and the v1 `dto` and `mapper`; `datatemplateelement..`, `datatemplateprocessor..`, `jpa.dataelement..`, `jpa.option..` | 65 | `ValueType`. Read by SQL in `FormDefinitionJdbcReader` |
| **Lists** (entries; Reference today) | `jpa.reference..` | 6 | none. Read by SQL in `ReferenceEntryJdbcResolver` |
| **Assignments** | `jpa.assignment..` except the v1 `dto` and `mapper` | 7 | none (legacy-seams gap 4) |
| **Teams** | `jpa.team..`, `jpa.migration..` (the team form grant migration) | 9 | none (gap 4) |
| **Activities** | `jpa.activity..`, `jpa.project..` | 8 | none (gap 4) |
| **Places** | `jpa.orgunit..`, `jpa.orgunitgroup..`, `jpa.orgunitgroupset..`, `jpa.oulevel..` | 19 | none. Placement is read by SQL in `PlacementJdbcResolver` |
| **Access** (today the access snapshot) | `jpa.accessfilter..`, `userdetail..`, `security.authorization..`; `CurrentUserDetails`, `CurrentUserDetailsImpl`, `CurrentUserDetailsService`, `SecurityUtils` | 26 | none. `CurrentUserDetails` is a seam for `web.v2.caller` only ([legacy-seams](legacy-seams.md#seams)) |
| **Accounts** | `jpa.user..`, `jpa.userauthority..`, `jpa.usegroup..`, `jpa.userrefreshtoken..` except the v1 `dto`; the rest of `security..`; `service..` except `service.dto` | 25 | none. `DomainUserDetailsService` is a seam for `web.v2.config` only |
| **Old analytics** (retiring), with the outbox | `etl..`, `outbox..`, `jpa.datatemplategenerator..`; `CanonicalElement`, `CanonicalElementRepository`, `MetadataUpsertService`, `TemplateElement`, `SemanticType`, `DataType`; `PivotController` | 76 | `outbox.processing..` |
| **Submission feed** (parked) | `submission.feed..` | 20 | none |
| **Web edge**, v1 and v2 | `web.rest..` except `PivotController`; `web.v2..`; `clientrouteuse..`; `LastSeenFilter`. Client contracts that sit elsewhere: `apiquery..`, `common.feedback..`, `jpa.assignment.dto..` and `.mapper..`, `jpa.datatemplate.dto..` and `.mapper..`, `jpa.user.dto..`, `jpa.userrefreshtoken.dto..`, `service.dto..`, `EntitySaveSummaryVM`, `BaseMapper`, `BaseDto`, `ErrorCodeException`, `IllegalQueryException`, `FormSubmissionDataUtil` | 132 | none: nothing depends on the edge |
| **Shared: infrastructure** | the application package, `config..` (the composition root), `aop..`, `management..`, `web.filter..` except `LastSeenFilter`; `FailureShape`, `DatabaseFailures`, `CodeGenerator`, `UuidUtils`, `LatinDigits` | 34 | everything |
| **Shared: generic base** (the inherited object model) | `common` (identifiable objects and their services), `common.enumeration..`, `common.repository..`, `common.translation..`, `jpa.common..`, `jpa.auditing..` | 34 | everything to legacy code; nothing to new code (`NewCodeSeamsTest`) |

540 classes in all: top-level classes, with nested and JPA metamodel classes folded into theirs.

Activities and assignments are separate modules (reviewed 2026-12-07): merging them would only move five of their
pairs inside one module, with no coupling removed.

## The APIs

An API row names a class, with its nested types, or a package with its subpackages. Rows are added only by a step's
reviewed design note, for types designed by job. They are never added by relabelling today's internals.

Today's rows are the write path, the journal's readers and the normalizer for submissions, the value-type vocabulary
for forms, and the outputs' seam for the old analytics: the seams [legacy-seams.md](legacy-seams.md#seams) already
names, and the readers the old ETL uses. A module with no API is reached only through its internals today; each
concept's step gives it one.

## The Generic Base

The inherited object model is shared code, not a module, and reaches no module by design. Today it gives 105 classes
in ten modules the same behaviour: phone uids minted in constructors, logins as audit identity, access checks inside
repositories, v1's query language on every list, and entities as wire payloads. Each concept lifts that behaviour out
when it leaves the model, in its own step.
