# Module Map

Role: the modules the code is divided into, named by concept; what each offers the others; the rules between them, and
the architectural debt that crosses them

Status: LIVING

Every main class belongs to one module. The map refines the kinds in [legacy-seams.md](legacy-seams.md) by concept
and changes no class's kind: every retiring class is in the old analytics, every client contract in the web edge,
and every neutral class in shared infrastructure. Names follow the feature glossaries: form, place, entry, access
model. Package names are relative to `org.nmcpye.datarun`. The map is engineering's proposal, reviewed with the
module boundaries' design (2026-12-07); class counts were read at `99a3df81`, after that design's dead-code removals,
except submissions', the journal's, shared infrastructure's and the total, read at release E's freeze (step 1).

## The Modules

A row covers a package (`x`), a package with its subpackages (`x..`), or a class with its nested classes and its JPA
metamodel class. The most specific row wins: a class row first, then the longest package.

| Module | Today's code | Classes | API today: only what exists |
| --- | --- | --- | --- |
| **Submissions** | `jpa.datasubmission..` except the journal (`conflict` is conflict detection, called by the write path), `jpa.intake..`, `jpa.datasubmissionbatching..`, `submission.normalized..`; `FlowStatus`, the progress status | 73 | `SubmissionCommandService`, `SubmissionActor`, `HeldDecisionResult`; `CurrentSubmissionReader`, the old analytics' adapter; the normalizer's package, `submission.normalized`, without its JDBC readers (`.jdbc`) |
| **The journal** (step 1) | `jpa.datasubmission.revision..`: the only truth for submissions; its tables and stored keys are read and written here alone | 4 | `SubmissionJournal`, with its nested types: the typed reads by id, the named query `assignmentUsed`, the transitional `recordRowChange` ([submissions](../features/submissions/README.md#the-journals-shape)) |
| **Forms** | `jpa.datatemplate..` except the six old-analytics classes and the v1 `dto` and `mapper`; `datatemplateelement..`, `datatemplateprocessor..`, `jpa.dataelement..`, `jpa.option..`; `ValueTypeRendering` | 66 | `ValueType`. Read by SQL in `FormDefinitionJdbcReader` |
| **Lists** (entries; Reference today) | `jpa.reference..` | 6 | none. Read by SQL in `ReferenceEntryJdbcResolver` |
| **Assignments** | `jpa.assignment..` except the v1 `dto` and `mapper` | 7 | none (legacy-seams gap 4) |
| **Teams** | `jpa.team..`, `jpa.migration..` (the team form grant migration) | 9 | none (gap 4) |
| **Activities** | `jpa.activity..`, `jpa.project..` | 8 | none (gap 4) |
| **Places** | `jpa.orgunit..`, `jpa.orgunitgroup..`, `jpa.orgunitgroupset..`, `jpa.oulevel..` | 19 | none. Placement is read by SQL in `PlacementJdbcResolver` |
| **Access** (today the access snapshot) | `jpa.accessfilter..`, `userdetail..`, `security.authorization..`; `CurrentUserDetails`, `CurrentUserDetailsImpl`, `CurrentUserDetailsService`, `SecurityUtils`; `EntityScope`, `FormPermission` | 28 | none. `CurrentUserDetails` is a seam for `web.v2.caller` only ([legacy-seams](legacy-seams.md#seams)) |
| **Accounts** | `jpa.user..`, `jpa.userauthority..`, `jpa.usegroup..`, `jpa.userrefreshtoken..` except the v1 `dto`; the rest of `security..`; `service..` except `service.dto` | 25 | none. `DomainUserDetailsService` is a seam for `web.v2.config` only |
| **Old analytics** (retiring), with the outbox | `etl..`, `outbox..`, `jpa.datatemplategenerator..`; `CanonicalElement`, `CanonicalElementRepository`, `MetadataUpsertService`, `TemplateElement`, `SemanticType`, `DataType`; `PivotController` | 76 | `outbox.processing..` |
| **Submission feed** (parked) | `submission.feed..` | 20 | none |
| **Web edge**, v1 and v2 | `web.rest..` except `PivotController`; `web.v2..`; `clientrouteuse..`; `LastSeenFilter`. Client contracts that sit elsewhere: `apiquery..`, `common.feedback..`, `jpa.assignment.dto..` and `.mapper..`, `jpa.datatemplate.dto..` and `.mapper..`, `jpa.user.dto..`, `jpa.userrefreshtoken.dto..`, `service.dto..`, `EntitySaveSummaryVM`, `BaseMapper`, `BaseDto`, `ErrorCodeException`, `IllegalQueryException`, `FormSubmissionDataUtil` | 132 | none: nothing depends on the edge |
| **Shared: infrastructure** | the application package, `config..` (the composition root), `aop..`, `management..`, `web.filter..` except `LastSeenFilter`; `FailureShape`, `DatabaseFailures`, `CodeGenerator`, `UuidUtils`, `LatinDigits`, `StoredJson` | 35 | everything |
| **Shared: generic base** (the inherited object model) | `common` (identifiable objects and their services), `common.repository..`, `common.translation..`, `jpa.common..`, `jpa.auditing..` | 30 | none. It is shared, so no rule counts a use of it; that is not approval: the classes building on it are debt (D4), its reach into the modules is debt (D3), and new code may not use it (`NewCodeSeamsTest`) |

538 classes in all: top-level classes, with nested and JPA metamodel classes folded into theirs.

A concept's types are its module's wherever their package is, so every use of them from another module is recorded.
The four enumerations in `common.enumeration` are concept types, not shared code (the step's review, 2026-12-07):
`FlowStatus`, the progress status that the submissions glossary counts as a submission's current state, is
submissions'; `ValueTypeRendering` is forms'; `EntityScope` (assigned or managed) and `FormPermission` (what a user may
do with a form's submissions) are access's. The package has no row, so a new class there fails S3 until it is given its
concept's module.

Activities and assignments are separate modules (reviewed 2026-12-07): merging them would only move five of their
pairs inside one module, with no coupling removed.

The journal is its own module (step 1's design note; its freeze, release E). Every other module reaches it through
`SubmissionJournal` only: D1 and D2 hold legacy code to that, and S1 new code, so the journal's statements and shapes,
which read and write its tables and stored keys, stay its own. Its tables are named in SQL inside it alone
(`SubmissionWriteOwnershipTest`). It reaches shared code only, as the design note designs, and a test holds it there:
`StoredJson`, the exact-number reader of stored JSON that its shapes and the normalizer share, is shared infrastructure
by its job, so no module the journal serves is read by it in return.

## The APIs

An API row names a class, with its nested types, a package (`x`), or a package with its subpackages (`x..`). Rows are
added only by a step's reviewed design note, for types designed by job. They are never added by relabelling today's
internals.

A row names only what is really API (the step's review, 2026-12-07). `SubmissionCommand` is not, while its variants
carry the v1 payload, the entity and uids: `NewCodeSeamsTest` refuses it too, and the v1 routes' two uses of it are
debt (D2). The normalizer's package is; its JDBC readers (`submission.normalized.jdbc`), which read forms, places,
lists and accounts by SQL, are not, and the parked feed's ten pairs into them are [exceptions](#exceptions).

Today's rows are the write path, the old analytics' adapter and the normalizer for submissions, the journal's API
(step 1), the value-type vocabulary for forms, and the outputs' seam for the old analytics: the seams
[legacy-seams.md](legacy-seams.md#seams) already names, and the readers the old ETL uses. A module with no API is reached only through its internals today; each
concept's step gives it one.

## The Generic Base

The inherited object model is shared code, not a module. Today 105 classes in ten modules build on it, and it gives
them the same behaviour: phone uids minted in constructors, logins as audit identity, access checks inside
repositories, v1's query language on every list, and entities as wire payloads. D3 and D4 below record its reach into
the modules and the classes that build on it, as debt. Each concept lifts that behaviour out when it leaves the model,
in its own step.

The model's own types are listed in the test (`GENERIC_OBJECT_MODEL`): every base from the root,
`WithIdentifierEntity`, down to the generic routes and the v1 mappers. D4 checks every other class, the generic base's
own included, so a new class on the model fails wherever it sits, the model's own packages too.

## The Rules

[`ModuleBoundariesTest`](../../src/test/java/org/nmcpye/datarun/ModuleBoundariesTest.java) holds the map and the
APIs above and enforces them; change both together. A cross-module violation is a **pair**: a class, and another
module's class it uses, both top-level. The rules reuse `NewCodeSeamsTest`'s kinds and seams and copy neither: a seam
it opens to some new code only is open from there alone.

| Rule | Checks | Kind | Recorded at the baseline |
| --- | --- | --- | --- |
| **D1** Modules reach each other only through their APIs | the concept modules' legacy code (not new code, not the web edge, not shared) | debt | 260 pairs |
| **D2** The web edge reaches modules only through their APIs | the edge's legacy code: v1 controllers and client contracts | debt | 125 pairs |
| **D3** The generic base reaches no module | the generic base | debt | 35 pairs |
| **D4** No class builds on the generic object model | every class but the model's own types, the generic base's other classes included: no new entity, repository, service, access filter, generic route or v1 mapper on the model's bases, and no new base beside them | debt | 105 classes |
| **S1** New code reaches another module's new code only through its API | new code as `NewCodeSeamsTest` classifies it, v2 included | strict | 0; 10 exceptions (the parked feed) |
| **S2** Shared infrastructure reaches no module, the composition root aside | shared infrastructure, `config..` aside | strict | 0 |
| **S3** Every class has one module that agrees with its kind; every API row, exception and the composition root names something that occurs; every exception is complete, with a tracked authority and a typed exit, and is a pair its rule would report | the tables | strict | — |

The cross-module rules don't see debt growing inside a module; D4 guards its most common kind. `NewCodeSeamsTest`
still keeps new code off legacy code by kind; S1 adds only new code reaching into another module's new code. Shared
code is open to every module.

**The composition root** (`config..`) is exempt by name: wiring the modules is its job. Its 25 pairs today are caches
named by entity (`CacheConfiguration`), the security chain (`DomainUserDetailsService`, `CurrentUserDetails`,
`SecurityUtils`) and error reporting (`ExceptionTranslator`, `V2ProblemResolver`). No rule records or checks them;
each run prints them, by the module they reach (see [Left Out](#left-out)).

## The Debt

The debt rules' violations are committed in the debt store,
[`src/test/resources/archunit-debt`](../../src/test/resources/archunit-debt). **Every line there is architectural debt
to remove. Nothing there is approved design. Never add a line; a change may only remove lines.** The store's README
says so too. Nothing authorises a new line, neither a design note nor a decision. An agent never adds an exception on
its own: when a change needs one, it stops and reports. A reviewed design note or decision under `docs/` may authorise
an exception entry ([below](#exceptions)), with its exit, and never a debt line.

How the store works (ArchUnit 1.4.0's `FreezingArchRule`): `stored.rules` names each rule's file, and each file holds
one violation per line. [`archunit.properties`](../../src/test/resources/archunit.properties) turns the store's creation
and update off; a system property prefixed `archunit.` overrides a line. The baseline was recorded once, in the commit
that added the test.

- **A new violation fails the build**, named: `Rule 'modules reach each other only through their APIs' was violated
  (1 times): <origin> -> <target>`. Go through the target module's API instead.
- **A line whose violation is gone fails the build** too: "Updating frozen violations is disabled". Run
  `./mvnw test -Dtest=ModuleBoundariesTest -Darchunit.freeze.store.default.allowStoreUpdate=true`, which deletes only
  those lines, lower the rule's pin to the file's new size, and commit both with the change.
- **A renamed class** that holds debt: its lines are rewritten in place, one for one, in the same commit, and the line
  count doesn't change. Review checks that.
- **A rule's text** names its file. Changing it fails the build instead of starting a new record; rename the key in
  `stored.rules` in the same commit.
- **A missing store** fails the build. `freeze.refreeze`, which records every current violation again, is never used
  after the baseline.
- **Each rule's size is pinned** in the test: `D1_PIN` 259, `D2_PIN` 125 and `D3_PIN` 35 pairs, `D4_PIN` 105 classes.
  ArchUnit accepts a line added by hand for a violation that occurs; a file holding a different number of lines than
  its pin fails the build, so a shrink must lower its pin in the same commit and can never leave room for lines to be
  added back. Lower a pin with each shrink; never raise it.

Each run prints the debt per module: the pairs from it and into it, and its classes on the model; and the composition
root's pairs, which no rule records.

### Which Step Retires It

The readiness steps: **1** the journal API, **2** assignments, **3** teams, **4** access, **5** forms. A group of
pairs goes with the step that builds its target module's API, whose callers then move to it. Pairs into the web edge
are client contracts travelling inward, and the edge will offer no API: they go with the step of the module they
travel into. A module's classes on the model go with its own step. The pairs into `FlowStatus`, the progress status,
go with their source's step instead (engineering, at release E): assignments' to step 2, the old analytics' to their
retirement. Everything else is not yet planned. Each step's design note names the groups it retires. Counts at the
baseline:

| Step | Groups: source → target (pairs); classes on the model | Pairs | Classes |
| --- | --- | --- | --- |
| **1** the journal API; release E retired none ([below](#step-1-at-release-e)) | D1 into submissions: access 1, assignments 1, lists 3; D1 submissions → web edge 22; D2 web edge → submissions 16; D4 submissions 4 | 43 | 4 |
| **2** assignments | D1 into assignments: access 8, activities 1, forms 1, lists 1, places 2, submissions 5, teams 1; D1 assignments → web edge 8; D2 web edge → assignments 6; into `FlowStatus` from assignments' code: D1 `Assignment` 1, D2 its v1 payload and mapper (`AssignmentWithAccessDto`, `AssignmentWithAccessMapper`) 2; D4 assignments 4 | 36 | 4 |
| **3** teams | D1 into teams: access 6, accounts 1, assignments 4, submissions 1; D1 teams → web edge 8; D2 web edge → teams 5; D4 teams 4 | 25 | 4 |
| **4** access | D1 into access: accounts 9, activities 3, assignments 2, forms 6, places 5, submissions 9, teams 7; D1 access → web edge 20; D2 web edge → access 23; D3 generic base → access 9; D4 access 14 | 93 | 14 |
| **5** forms | D1 into forms: access 10, assignments 2, lists 1, submissions 5, the old analytics 23 (unless the old analytics retire first); D1 forms → web edge 28; D2 web edge → forms 27; D4 forms 23 | 96 | 23 |
| **The old analytics' retirement** (its exit event) | D1 the old analytics' `SubmissionContext` → `FlowStatus` 1 | 1 | 0 |
| not yet planned | D1 into accounts: access 5, submissions 2, teams 3; into activities: access 5, assignments 4, lists 1, submissions 2, teams 3; into places: access 2, assignments 4, lists 2, submissions 3; into lists: submissions 1; into the old analytics: forms 1, submissions 1 (the `canonical_element` write and the outbox insert, in the exit register); to the web edge from accounts 9, activities 1, lists 5. D2 web edge → accounts 23, activities 7, lists 2, places 14. D3 generic base → web edge 26 (v1's query language and errors). D4 accounts 7, activities 8, lists 2, places 16, web edge 23 | 126 | 56 |
| **All** | | **420** | **105** |

#### Step 1 at Release E

Release E built the journal's API and moved every reader of the journal to it, then made the journal its own module.
It retired none of step 1's 43 pairs and 4 classes: the readers it moved were submissions' own classes or reached
submissions' API already, and the assignment guard keeps its query on held uploads (the design note's review moved
that pair from E to the lifecycle move). Its design note assigns the rest by release, measured in the store at E:

| When | Pairs | Classes |
| --- | --- | --- |
| **R1**, the write appending first: D1 submissions → web edge 22; D1 lists → submissions 3; D2 the v1 upload mapper → the entity 1, and the v1 submission and hold routes → `SubmissionCommand` 2 | 28 | 0 |
| **The v1 submission reads' retirement, and R2:** D2 `DataSubmissionResource` → the entity, its repository and its service 3; D1 `DataSubmissionFilter` → the entity 1; D4 the entity, its repository and its two services, once the row is no longer an entity | 4 | 4 |
| **The lifecycle move**, or the room slice if first: D2 the v1 hold route and `HeldDecisionRequest` → the hold types 7; D1 the assignment guard → `HeldSubmissionRepository` 1 | 8 | 0 |
| **No step 1 release:** D2 `GoLiveRuleResource` → `GoLiveRule`, `GoLiveRuleService` 2, configuration; D2 `DataSubmissionUploadV1Dto` → `FlowStatus` 1, recorded by step 0's review after the note was written: the DTO is the phones' versioned upload payload (`/bulk?referenceVersion=1`, `/bulk/practice`), which the v1 reads' retirement leaves in place. A wire payload tied to a domain type couples the phone contract to the domain; **step C retires it** by giving the v1 edge its own wire type for the status, translated at the edge (coordinator, 2026-12-08) | 3 | 0 |

### Exceptions

An exception is a recorded decision, never a convenience. It is an entry of `EXCEPTIONS` in the test, its fields typed
by [`ArchitectureExceptions`](../../src/test/java/org/nmcpye/datarun/ArchitectureExceptions.java):

- **the rule and the class pair** (for D4, the class and the model type it builds on). The rule must check the origin
  and report the pair, and the pair must still occur;
- **what authorised it**: a tracked file under `docs/` that records the decision, a design note or a decision record
  under `docs/features/<feature>/adr/`, optionally with `#a-heading`. The build checks that the file and the heading
  exist. The private review notes are outside the repository and the build can't check them, so a decision recorded
  only there, an owner's included, authorises nothing until a tracked file records it;
- **the reason**;
- **the exit**, what retires it, one of a closed set: a readiness step (1 to 5, [above](#which-step-retires-it)), a
  tracked note under `docs/` that exists, or a named event from the test's fixed list, each recorded in a tracked file:
  the feed's fate, the old app's version gate, the old analytics' retirement, the claim loop leaving `etl`. Never free
  text, so never a date and never "never". A new event is a reviewed change to that list.

An exception never enters the store. S3 fails on a missing field, an authority or note the build can't find, a pair the
rule would not report, and once the pair no longer occurs, so the list only shrinks. The build checks that the
authority exists, not what it says: that it records this decision is review's.

Recorded: S1, the parked feed into the normalizer's JDBC readers, ten pairs from `DictionaryPublisher`, `FeedWriter`,
`FormDefinitions`, `Reconcile` and `SubmissionPublisher` to `FormDefinitionJdbcReader`, `Placement`,
`PlacementJdbcResolver`, `ReferenceEntryJdbcResolver`, `StoredSubmissionJdbcReader` and `UserJdbcResolver`.
Authorised by the [feed's README](../features/submission-feed/README.md) (the approved design parks it, N63); exit:
the feed's fate.

`NewCodeSeamsTest`'s leftovers, breaches and breaching uid uses are exceptions too, with the same typed fields
([legacy-seams.md](legacy-seams.md#exceptions)): one exception system.

The release gate runs all of it: `scripts/release/verify.sh` runs `./mvnw test`.

## Left Out

- **126 pairs and 56 classes have no planned step** ([the table above](#which-step-retires-it)): the store records
  them, and nothing retires them yet. They stay debt until a step is planned for them, and no step may treat them as
  settled.
- **A recorded pair covers every use between its two classes.** The store's unit is the class pair, not ArchUnit's
  dependency line (1,365 at the design's measure, changing with every rename in legacy code), so a class with a
  recorded pair may add further calls, fields or uses of the same target class without failing. Only a new pair fails.
- **The composition root (`config..`) is exempt** from every rule: its 25 pairs (caches by entity, the security
  chain, error reporting) are neither recorded nor checked. Each run prints them, so their growth shows in the test's
  output, not as a failure.
- **The build checks that an exception's authority exists, not what it says**: that the file records the decision is
  review's.
- **New classes in legacy packages** are not counted; the debt rules fail any cross-module pair they add, and D4 any
  of them on the model.
- **SQL** is not seen: the normalizer's readers and the old ETL's dimensions cross modules by SQL.
  `NewCodeSeamsTest`'s scan covers new code's SQL only.
- **Spring Modulith**, for now: it takes each direct subpackage of the main package as a module and that package as
  its API, so here it would see layers, not concepts, and it keeps no baseline. It becomes worth a spike when a concept
  has moved under one package with its API there and its debt is gone.
