# Legacy Seams

Role: the map of the old structures new code meets: their kinds, the seams it uses, the exceptions, and the gaps

Status: LIVING

[`NewCodeSeamsTest`](../../src/test/java/org/nmcpye/datarun/NewCodeSeamsTest.java) holds the same lists and
enforces them; change both together. Facts and line numbers were read from `develop` at `844d91b9` on 2026-11-26,
except the client route use rows (`clientrouteuse` under New Code, and the app version row under Client Contracts),
read from `feat/client-route-use` on 2026-12-01, the login-as-identity row, read from `feat/submission-actor-ids`
on 2026-12-01, and the journal's head reader and the old readers' current state, read from `feat/journal-head-seam` on
2026-12-06. The kinds, the gaps and the exit register follow the design the owner approved on 2026-12-07 (N63;
[submissions](../features/submissions/README.md)).
Package names are relative to `org.nmcpye.datarun`. The modules these structures belong to, and what each offers the
others, are in [module-map.md](module-map.md).

## Kinds

| Kind | What it is | New code |
| --- | --- | --- |
| Retiring derived | derived from submissions; they never shape the core, and leave as the [exit register](#exit-register) says. Superseded 2026-12-07: "replaced by the feed" (the feed is parked) | no dependency, either way: a legacy output's failure never aborts new work, and delays it by at most one retry |
| Transitional | the outbox: an edge integration artifact, staying while the old analytics consume it | only through its seam |
| System of record | data and rules old code still owns | only through its seam |
| Client contract | what installed phones and the admin's tools rely on | none: adapted at the edge |
| Neutral infrastructure | configuration and shared plumbing | any use |

## New Code

| Package | What it is |
| --- | --- |
| [`submission.normalized`](../../src/main/java/org/nmcpye/datarun/submission/normalized/) | the submission normalizer: a stored submission and its form's definitions in, values by field id and row id out; pure (`NormalizedSubmissionPurityTest`) |
| [`submission.normalized.jdbc`](../../src/main/java/org/nmcpye/datarun/submission/normalized/jdbc/FormDefinitionJdbcReader.java) | `FormDefinitionJdbcReader`: every version of a form with its data element and option set ids, and those sets' options, in one statement |
| [`submission.feed`](../../src/main/java/org/nmcpye/datarun/submission/feed/) | the feed's switch and reader role; `publisher` writes the form dictionary and the submission streams. Parked since 2026-12-07 (N63): switched off, never published |
| [`web.v2`](../../src/main/java/org/nmcpye/datarun/web/v2/) | v2's conventions (`api-v2.md`): problems, its security chain, `ApiCaller`, ids, paging, idempotent commands |
| [`jpa.datasubmission.revision`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/revision/) | the journal. Its API, [`SubmissionJournal`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/revision/SubmissionJournal.java), with its types nested: submissions by id and in batches (identity and head), head versions, accepted revisions, by ids only, over both payload schemas and accepted revisions only ([the journal's shape](../features/submissions/README.md#the-journals-shape)); the named query `assignmentUsed`, the assignment guard's question by the assignment's id; and `recordRowChange`, the write path's transitional record of a change, which copies the row as a schema-0 item (`RowChangeRecorder`) until R1. Its legacy edge, `ItemReader`, turns the uids schema-0 items store into ids. Every reader of submissions' state reads through the API (release E): the old analytics' adapter, conflict detection, the parked feed and the assignment guard |
| [`jpa.datasubmission.conflict`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/conflict/) | conflict detection, called by `SubmissionUploads` for each upload item, which gives it plain values: the stored state, the phone copy with its row id tag, the uploader's user id, and a neutral refusal kind for the move rule. It reads the submission's accepted revisions, with their states, from the journal's API, and a baseline by its command |
| [`clientrouteuse`](../../src/main/java/org/nmcpye/datarun/clientrouteuse/) | the client route use record (`telemetry.client_route_use`): which client signature calls which route family, by user id, from values `LastSeenFilter` shapes |

## Retiring Derived

| Structure | Code | Note |
| --- | --- | --- |
| `analytics.tall_canonical`, `analytics.events`, `analytics.dim_*`, `etl_runs` | [`etl`](../../src/main/java/org/nmcpye/datarun/etl/): the tall and events writers, their transformers, the dimensions | `etl` is also, for now, the home and name of the outbox's claim loop (Transitional) |
| schema `pivot`, `analytics.pivot_manifest`, `analytics.canonical_element_config` | [`etl/pivot`](../../src/main/java/org/nmcpye/datarun/etl/pivot/), [`PivotController`](../../src/main/java/org/nmcpye/datarun/web/rest/v1/PivotController.java) | per-form views over tall, admin route |
| the outbox's `payload`, a copy of `form_data` | written by [`DefaultDataSubmissionService.java:215`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/service/DefaultDataSubmissionService.java#L215) | no code reads it: the claim loads it ([`OutboxClaimReader.java:105`](../../src/main/java/org/nmcpye/datarun/outbox/repository/OutboxClaimReader.java#L105)), and the ETL reads the submission's current state ([`EventProcessorServiceImpl.java:56`](../../src/main/java/org/nmcpye/datarun/etl/service/impl/EventProcessorServiceImpl.java#L56)) |
| `canonical_element` | [`CanonicalElement`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplate/CanonicalElement.java), [`CanonicalElementRepository`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplate/repository/CanonicalElementRepository.java), [`MetadataUpsertService`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplate/repository/MetadataUpsertService.java), [`jpa/datatemplategenerator`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplategenerator/) with `TemplateElement`, `SemanticType`, `DataType` | only the ETL and the pivots read it; publishing a form version writes it in the same call ([`DataTemplateInstanceServiceImpl.java:144`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplate/service/DataTemplateInstanceServiceImpl.java#L144)) |
| `error_event` | none since 6.5.5 | table only |
| `canonical_element_anchor`, `outbox_event` | none | tables only |

## Transitional: The Outbox

| Structure | Code | Seam for new code | Never touch |
| --- | --- | --- | --- |
| `outbox`, `outbox_processing` | [`outbox`](../../src/main/java/org/nmcpye/datarun/outbox/); its claim loop still lives in [`etl/orchestrator`](../../src/main/java/org/nmcpye/datarun/etl/orchestrator/) and [`etl/admin`](../../src/main/java/org/nmcpye/datarun/etl/admin/) (debt: move it to `outbox.processing` and rename it) | `outbox.processing`: `ChangeOutput` and `ChangeReference` (a change as a submission id and version), `DeferredWork` (an output's work behind the live changes), `ChangeBacklog` (the changes recorded and not yet processed) | the table, `OutboxDto`, the claim and processing services |

The outbox is an edge integration artifact, and the core must not depend on it. The write path inserts every row,
beside the revision it announces ([`DefaultDataSubmissionService.java:146`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/service/DefaultDataSubmissionService.java#L146)):
the pattern's emission point and the outbox's only insert, which goes if the journal becomes the single change
record. Each row references its revision
([`20261124-outbox-revision-key.xml:32`](../../src/main/resources/config/liquibase/changelog/etl/20261124-outbox-revision-key.xml#L32)).
One link runs the wrong way today: the write path copies `form_data` into `payload`, until the retention step (C3).
The other, the journal's gap repair, which read outbox rows without a version as its cue, is gone from release E: no
pre-journal image is a rollback target. Whether the outbox should exist beside the journal at all is an open question, for a later spike.
*(Answered 2026-12-07: the outbox retires with the old analytics, its only consumer (N59; the approved design's
retirement section, N63). See the [exit register](#exit-register).)*

## Systems Of Record

The configuration and access rows describe current behaviour; the target access model is
[`docs/features/access-scope/`](../features/access-scope/CONTEXT.md) (decision B, owner, 2026-12-01, N51), whose first
slice, role lines, is designed in submission review's spec §8 and not built. *Role lines superseded 2026-12-08 (owner,
N69; the design sweep's decision 2): the access design note designs the model's first slice.*

| Area | Tables | Code | Seam for new code | Never touch |
| --- | --- | --- | --- | --- |
| Submissions | `data_submission` with `form_data` | [`DataSubmission`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/DataSubmission.java), [`repository`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/repository/), [`service`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/service/) (persistence port), [`validation`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/validation/) | write: [`SubmissionCommandService`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/command/SubmissionCommandService.java) and [`SubmissionActor`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/command/SubmissionActor.java), with no command variant yet. Read: the normalizer's [`StoredSubmission`](../../src/main/java/org/nmcpye/datarun/submission/normalized/StoredSubmission.java) and [`StoredJson`](../../src/main/java/org/nmcpye/datarun/utils/StoredJson.java), which no reader fills (gap 1) | the entity, repository, port and `StoredSubmissionGuard`; the write path's internals `SubmissionUploads`, `SubmissionLock`, `HeldSubmissionDecisions` |
| Submissions | `journal.submission_revision`; its shape and API: [the journal's shape](../features/submissions/README.md#the-journals-shape) | [`jpa/datasubmission/revision`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/revision/) | the journal's API, `SubmissionJournal`: reads by id, the named query `assignmentUsed`; only `DefaultDataSubmissionService` records a change (`recordRowChange`) | the table outside the package |
| Submissions | `held_submission`, `go_live_rule` | [`jpa/intake`](../../src/main/java/org/nmcpye/datarun/jpa/intake/) | `SubmissionCommandService` (release, discard) | repositories, `SubmissionIntake`, `GoLiveRuleService` |
| Submissions | repeat ids for old phones | [`MigrationRepeatIdGenerator`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmissionbatching/job/MigrationRepeatIdGenerator.java) | the write path, internally | the class |
| Reference lists | `reference_entry` | [`jpa/reference`](../../src/main/java/org/nmcpye/datarun/jpa/reference/) | `ReferenceEntryJdbcResolver`: entries' ids by uid or id (gap 5) | all |
| Form definitions | `data_template`, `data_template_version` (`fields`, `sections`), `data_element`, `option_set`, `option_value` | [`jpa/datatemplate`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplate/), [`datatemplateelement`](../../src/main/java/org/nmcpye/datarun/datatemplateelement/), [`datatemplateprocessor`](../../src/main/java/org/nmcpye/datarun/datatemplateprocessor/), [`jpa/dataelement`](../../src/main/java/org/nmcpye/datarun/jpa/dataelement/), [`jpa/option`](../../src/main/java/org/nmcpye/datarun/jpa/option/) | read: `FormDefinitionJdbcReader` and `SubmissionNormalizer`; vocabulary: [`ValueType`](../../src/main/java/org/nmcpye/datarun/datatemplateelement/enumeration/ValueType.java) | entities, repositories, `TemplateVersionResolver`, `TemplateVersionContext`, processors, element configuration |
| Configuration | `assignment`, `team` (team form grants in `form_permissions`), `team_user`, `team_managed_teams`, `org_unit`, `ou_level`, `org_unit_group*`, `activity`, `project` | [`jpa/assignment`](../../src/main/java/org/nmcpye/datarun/jpa/assignment/), [`jpa/team`](../../src/main/java/org/nmcpye/datarun/jpa/team/), [`jpa/orgunit`](../../src/main/java/org/nmcpye/datarun/jpa/orgunit/), `jpa/orgunitgroup`, `jpa/orgunitgroupset`, `jpa/oulevel`, [`jpa/activity`](../../src/main/java/org/nmcpye/datarun/jpa/activity/), `jpa/project` | none (gap 4) | all |
| Accounts, access scope | `app_user`, `app_authority`, `app_user_authority`, `refresh_token`, `user_group`; the access snapshot built per request | [`jpa/user`](../../src/main/java/org/nmcpye/datarun/jpa/user/), `jpa/userauthority`, `jpa/userrefreshtoken`, `jpa/usegroup`, [`security`](../../src/main/java/org/nmcpye/datarun/security/), [`jpa/accessfilter`](../../src/main/java/org/nmcpye/datarun/jpa/accessfilter/), `userdetail`, `jpa/migration` | identity: [`ApiCaller`](../../src/main/java/org/nmcpye/datarun/web/v2/caller/ApiCaller.java), through its seam (conflict detection also reads `CurrentUserDetails`, listed under Exceptions); the v2 chain resolves the token with `DomainUserDetailsService`. Scope: none (gap 4) | `CurrentUserDetails`, `SecurityUtils`, `AssignmentFormAccessService`, `UserAccessService` and its filters |
| Generic internals | none of their own | [`jpa/common`](../../src/main/java/org/nmcpye/datarun/jpa/common/), `common` (entity bases, `IdentifiableObjectService` family), `common.enumeration`, `common.repository`, `common.translation`, [`jpa/auditing`](../../src/main/java/org/nmcpye/datarun/jpa/auditing/), `service` | none | all |

The old readers read current state through the journal's API. The old ETL reads a submission through
[`CurrentSubmissionReader`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/repository/CurrentSubmissionReader.java),
the old analytics' one adapter, old code beside the repository (release E). It looks the submission up by the uid the
outbox names it by, the one lookup by the phones' uid it may make (G3), and turns what the API gives by id back into
the uids the old analytics key by, in one statement of its own over `data_template`, `data_template_version`,
`assignment`, `team`, `activity` and `org_unit`: SQL in old code, which no rule sees, retiring with the old analytics
(exit register). The team is the assignment's, by decision A3. From the row it reads only
([`LegacyRowFields`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/repository/LegacyRowFields.java)),
legacy reading legacy until R3: the serial number, which only the old analytics key by, so the journal's API does not
carry it (N63); and the two fields the journal does not carry for older submissions, the creator's login and the start
of filling the form. The login the ETL writes to `analytics.events.last_modified_by` is the login, read
through `UserRepository` when the change is processed, of the user the head names by id: the uploader an admin acted
for (a held release), else the actor; none for a baseline, which names no user. Retiring code takes no dependency on
the journal (rule a): the adapter is the system of record's. Its output is unchanged where every stored uid names its
row and each head's team copy is its assignment's team (`OldAnalyticsOutputIT`, a golden dump recorded before the
move); `scripts/ops/old-analytics-journal-reads.sql` counts the submissions on a database where it would change, and
what R3 changes for them.

Where today's seams serve new code poorly:

- Write path: every [`SubmissionCommand`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/command/SubmissionCommand.java)
  variant carries a client contract or a uid: the phone payload (`:18`, `:25`), the entity (`:32`), a uid
  (`:36`), the v1 held-decision request (`:43`, `:51`). The upload answers `EntitySaveSummaryVM`, its failures
  as `ErrorCode` text ([`SubmissionUploads.java:637`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/command/SubmissionUploads.java#L637)).
  `SubmissionActor` carries the login and the whole access snapshot ([`SubmissionActor.java:20`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/command/SubmissionActor.java#L20)).
- Form definitions are read by form id, and `StoredSubmission` carries the form and version ids its reader
  resolved from the stored uids (`StoredSubmissionJdbcReader`, through `FormDefinitionJdbcReader.ids`).
- Stored references are uids: `data_submission` keeps form, version, assignment, team, org unit and activity
  by uid ([`DataSubmission.java:75`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/DataSubmission.java#L75) to `:103`),
  and the journal's metadata copies them ([`20261124-submission-revision.xml:142`](../../src/main/resources/config/liquibase/changelog/data_submission/20261124-submission-revision.xml#L142)).
  The edge readers below read the copy's keys by name; their way in is the journal's design note's
  ([the journal's shape](../features/submissions/README.md#the-journals-shape)).
- Access: the snapshot speaks team, activity and form uids ([`CurrentUserDetails.java:70`](../../src/main/java/org/nmcpye/datarun/security/CurrentUserDetails.java#L70) to `:78`),
  and v2's chain rebuilds all of it on every request, teams found by login
  ([`CurrentUserDetailsService.java:44`](../../src/main/java/org/nmcpye/datarun/security/CurrentUserDetailsService.java#L44)),
  though `ApiCaller` keeps only the id and authorities.

## Client Contracts

| Contract | Edge adapter | What travels inward today (debt) |
| --- | --- | --- |
| Phone uploads: `bulk?referenceVersion=1`, `bulk/practice`, legacy `bulk` | [`web/rest/v1/datasubmission`](../../src/main/java/org/nmcpye/datarun/web/rest/v1/datasubmission/): resource, `DataSubmissionUploadV1Dto`, `DataSubmissionUploadV1Mapper` | the DTO is the command item, mapped inside the write path ([`SubmissionUploads.java:307`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/command/SubmissionUploads.java#L307)); held uploads are replayed from it ([`HeldSubmissionDecisions.java:85`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/command/HeldSubmissionDecisions.java#L85)) |
| Held-upload and go-live admin routes | [`web/rest/v1/intake`](../../src/main/java/org/nmcpye/datarun/web/rest/v1/intake/) | `HeldDecisionRequest` is the command's selection |
| Sync: assignments, forms, form templates and versions | [`web/rest/postgres/assignment`](../../src/main/java/org/nmcpye/datarun/web/rest/postgres/assignment/), [`web/rest/v1/formtemplate`](../../src/main/java/org/nmcpye/datarun/web/rest/v1/formtemplate/); DTOs and mappers in `jpa/assignment/{dto,mapper}`, `jpa/datatemplate/{dto,mapper}` | services return v1 DTOs ([`AssignmentService.java:24`](../../src/main/java/org/nmcpye/datarun/jpa/assignment/service/AssignmentService.java#L24)); `DataTemplateInstanceDto` is the upload's template model ([`TemplateVersionContext.java:14`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplate/TemplateVersionContext.java#L14)) |
| Login, refresh, profile | [`web/rest/v1/authenticate`](../../src/main/java/org/nmcpye/datarun/web/rest/v1/authenticate/), [`web/rest/v1/account`](../../src/main/java/org/nmcpye/datarun/web/rest/v1/account/) (`CurrentUserProfileV1`) | the token's subject is the login, resolved by `DomainUserDetailsService` for v1 and v2; `ApiCaller` keeps the user id |
| Reference lists | [`web/rest/v1/referenceentry`](../../src/main/java/org/nmcpye/datarun/web/rest/v1/referenceentry/) | none |
| App settings (app 6.1.3 and later) | [`web/rest/v1/appsettings`](../../src/main/java/org/nmcpye/datarun/web/rest/v1/appsettings/): `AppSettingsV1`, from `AppSettingsProperties` | none: configuration only, no module behind it |
| Inherited generic routes, query language | [`web/rest/common`](../../src/main/java/org/nmcpye/datarun/web/rest/common/), [`web/rest/postgres`](../../src/main/java/org/nmcpye/datarun/web/rest/postgres/), [`apiquery`](../../src/main/java/org/nmcpye/datarun/apiquery/) | the routes serialize entities directly as their payload ([`BaseReadResource.java:69`](../../src/main/java/org/nmcpye/datarun/web/rest/common/BaseReadResource.java#L69) to `:76`) |
| The app version, the account's last visit, and client route use | [`LastSeenFilter`](../../src/main/java/org/nmcpye/datarun/web/filter/LastSeenFilter.java) reads the phones' `X-App-Version` header ([`:44`](../../src/main/java/org/nmcpye/datarun/web/filter/LastSeenFilter.java#L44)) and puts the version it accepts in the request's log context while the request runs ([`:89`](../../src/main/java/org/nmcpye/datarun/web/filter/LastSeenFilter.java#L89)), where the log line of a refused upload item reads it; and after the chain each request's route pattern, handler method and `User-Agent` for `telemetry.client_route_use` ([`:130`](../../src/main/java/org/nmcpye/datarun/web/filter/LastSeenFilter.java#L130)): which client signature calls which route, read with SQL before a client contract is retired | it writes account data from it ([`:111`](../../src/main/java/org/nmcpye/datarun/web/filter/LastSeenFilter.java#L111)) |
| v1 errors | [`ExceptionTranslator`](../../src/main/java/org/nmcpye/datarun/web/rest/errors/ExceptionTranslator.java); codes in [`common/feedback`](../../src/main/java/org/nmcpye/datarun/common/feedback/), thrown as `ErrorCodeException` | codes are raised deep in old domain code |
| uids | every configuration table's `uid`; phones name records by uid | stored references and the access snapshot, above |
| Login as identity | `created_by`, `last_modified_by` ([`SpringSecurityAuditorAware.java:16`](../../src/main/java/org/nmcpye/datarun/security/SpringSecurityAuditorAware.java#L16)), `held_submission.submitted_by` and `decided_by`. Ids are stored beside three of them: `data_submission.created_by_user_id`, written at creation ([`DefaultDataSubmissionService.java:112`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/service/DefaultDataSubmissionService.java#L112)), and `held_submission.submitted_by_user_id` and `decided_by_user_id`; a release finds its uploader by id, by login only where the id is NULL ([`HeldSubmissionDecisions.java:217-219`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/command/HeldSubmissionDecisions.java#L217-L219)) | `SubmissionActor.login`; a submission's creator is compared by id, and by login only where it has no creator id ([`StoredSubmissionGuard.java:75`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/validation/StoredSubmissionGuard.java#L75)) |

## Neutral Infrastructure

`config` (activation switches, the JWT converter, properties), `web.filter` (request ids), `aop`,
`management`, the application class, and `FailureShape`, `DatabaseFailures`, `CodeGenerator` (new ids with
`nextUlid`; `generateUid` mints phone uids), `UuidUtils` and `LatinDigits`.

## Seams

| Seam | Used from | For |
| --- | --- | --- |
| `SubmissionCommandService`, `SubmissionActor` | any new code | the single write path; no command variant is a seam until one carries no client contract and no uid |
| `ValueType` | any new code | the stored value-type vocabulary in the normalizer's definitions |
| `CurrentUserDetails` | `web.v2.caller` | `ApiCaller` keeps the user id and authorities |
| `DomainUserDetailsService` | `web.v2.config` | the v2 chain authenticates as v1 does |
| `outbox.processing` | any new code | the outputs' seam: `ChangeOutput`, `ChangeReference`, `DeferredWork`, `ChangeBacklog` |
| SQL: `data_template`, `data_template_version`, `data_element`, `option_set`, `option_value` | `FormDefinitionJdbcReader` | the normalizer's form definitions with their option sets' options, and a form's and a version's ids by uid |
| SQL: `data_submission` | the journal package | the journal copies the row it records |
| SQL: `data_submission` | `submission.normalized.jdbc.StoredSubmissionJdbcReader` | the parked feed's pages of stored submissions in id order, with their forms by stored uid, and the entry times the feed publishes (the row's, the creating upload's); heads and the facts fixed at creation come from the journal's API by id (release E). The page stays on the row until the feed's fate is decided |
| SQL: `data_template`, `data_template_version`, `activity`, `org_unit`, `assignment` | `jpa.datasubmission.revision.ItemReader` | the journal's legacy edge: the rows the uids of schema-0 items (form version, placement) and the identity record's form uid name, turned into ids in the same statements; until R2 converts every item |
| SQL: `app_user` | `submission.normalized.jdbc.UserJdbcResolver` | a `Username` value's login text to a user id: exactly, else the one login matching ignoring case |
| SQL: `assignment`, `team`, `org_unit`, `activity` | `submission.normalized.jdbc.PlacementJdbcResolver` | the placement's reads after decision A3: assignments' teams by id, and the teams, org units and activities a stored value names, by uid or id, into ids. A submission's own placement comes from the journal's API (release E) |
| SQL: `reference_entry` | `submission.normalized.jdbc.ReferenceEntryJdbcResolver` | the list entries a stored value names, by uid or id, into ids |

Engineering planned `StoredSubmissionJdbcReader` and `PlacementJdbcResolver` (2026-11-26), and the feed built them;
the feed's contract revision (2026-11-27) added `UserJdbcResolver`, `ReferenceEntryJdbcResolver` and the stored-value
reads of the placement resolver.

## Exceptions

| Class | Depends on | Until |
| --- | --- | --- |
| [`OutboxClaimServiceImpl`](../../src/main/java/org/nmcpye/datarun/outbox/service/impl/OutboxClaimServiceImpl.java) | `etl.config.EtlProperties` (its claim lease) | the claim loop leaves `etl` |
| [`OutboxProcessingServiceImpl`](../../src/main/java/org/nmcpye/datarun/outbox/service/impl/OutboxProcessingServiceImpl.java) | `etl.service.EtlRunService` (outcomes counted on the ETL's run) | the claim loop leaves `etl` |
| [`DataTemplateInstanceServiceImpl`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplate/service/DataTemplateInstanceServiceImpl.java) | `TemplateElementGeneratorService`: publishing a form version writes `canonical_element` in the same call ([`:144`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplate/service/DataTemplateInstanceServiceImpl.java#L144)) | the old analytics retire, `canonical_element` with them |

`NewCodeSeamsTest` lists each with this section as what authorised it and its exit as a named event, typed as every
exception is ([module-map.md](module-map.md#exceptions)).

Known and unguarded: [`CacheConfiguration.java:139`](../../src/main/java/org/nmcpye/datarun/config/CacheConfiguration.java#L139) names
`RefTypeValueResolutionService.REF_RESOLUTION_CACHE_NAME`, a constant the compiler inlines, so no rule sees this use
of `etl`.

Uids in new code and `outbox.processing` (owner, 2026-11-26: new work keys by ids, and the 11-character uid is an
alias for installed phones only). An edge adapter turns the stored uids into ids; a breach keys by uid, an exception
with what authorised it and its exit ([module-map.md](module-map.md#exceptions)), and none is listed now. The table lists what G2 finds and `UID_USES` lists: members named
for a uid, uid accessor calls, uid columns in SQL (`uid` or ending in `_uid`), and a uid column, JSON key or bind
parameter named by a literal that is only its name (`uid`, ending in `_uid`, or camelCase ending in `Uid` or
`Uids`, such as `teamUid`). A `Username` value's login text is adapted the same way, at the same edge, so new code names users by id;
G2 sees uids only, so the login row is not checked by it.

| Class | Members | Kind | Why |
| --- | --- | --- | --- |
| `FormDefinitionJdbcReader` | `ids(formUid, versionUid)`; SQL `uid`; binds `formUid`, `versionUid` by name | edge | turns the form and version uids a stored submission names, and the data element and option set uids a version's fields name, into ids |
| `FormVersionDefinition` | `parse(fieldIdForUid, optionSetIdForUid)` | edge | turn the data element and option set uids a template's fields name into ids |
| `StoredSubmissionJdbcReader` | SQL `template_uid`, read by name; `StoredForm.templateUid` | edge | its page reads the form a submission's row stores by uid, and turns it into an id once; heads come from the journal's API by id |
| `UserJdbcResolver` | SQL `app_user.login`; `ids(logins)` | edge | turns the login text a `Username` value names a user by into the user's id |
| `PlacementJdbcResolver` | SQL `uid` | edge | finds the team, org unit or activity a stored value names by uid or id, to turn it into its id |
| `ReferenceEntryJdbcResolver` | SQL `uid` | edge | finds the list entry a stored uid or id names, to turn it into its id |
| `SubmissionNormalizer` | names `_submissionUid` | edge | the row structure key phones store on rows, left out of the values, never read as a uid |
| `ByUidOrId` | reads `uid` by name | edge | reads each row's uid beside its id, to map the text a stored value holds, uid or id, to the row's id |
| `ItemReader` | SQL `uid`, `template_uid`, `template_version_uid`, `activity_uid`, `org_unit_uid`, `assignment_uid`; `idOfClientUid(clientUid)`, binds `clientUid` | edge | the journal's legacy edge: turns the uids schema-0 items and the identity record store into ids in its statements, until R2; finds a submission's id by the phones' uid, for the lookup only the edges make (G3) |
| `SubmissionJournal` | `submissionByClientUid(clientUid)` | edge | the API's one lookup by the phones' uid, for the edges G3 names; it returns no uid |

**The phones' uid for a submission** (G3 in `NewCodeSeamsTest`). The design and its history use ids, never uids
(owner): the uid an installed phone names a submission by is kept on the identity record for matching re-sends, and
nothing in the journal's API, in payload schema 1 or in a named query takes or returns it, but one lookup,
`SubmissionJournal.submissionByClientUid`. Only the edges that receive the uid may call it, each named in the rule with
its reason, and the rule names only classes that call it (the release's review, 2026-12-08): today the old analytics'
adapter (`CurrentSubmissionReader`). The v1 upload edge's uid matching (`SubmissionLock`) reads the row today and joins
the list when it asks the journal, from R1. Any other caller fails the build, and so does a named class that never
calls it.

## Exit Register

Each legacy piece on this map: its replacement, its cutover condition, how that condition is measured, and the step
that removes it. Steps are numbered as in the [approved sequence](../features/submissions/README.md#the-sequence):
proposals the owner approved on 2026-12-07 (N63), each designed before it is built. "Not yet planned" means no step of
that sequence removes it. A change that adds, replaces or removes a legacy piece updates its row.

Beside the register (design approved, N63): `NewCodeSeamsTest` keeps new code off legacy (code); `ModuleBoundariesTest`
([module-map.md](module-map.md)), which replaced the ratchet test planned as step 0b, records the dependencies
across modules and the classes on the generic object model as debt, which can only shrink; and the route-use record
(`telemetry.client_route_use`, since 6.5.9) is the evidence for each client contract's cutover.

| Legacy piece | Replacement | Cutover condition | Measured by | Removed at |
| --- | --- | --- | --- | --- |
| `data_submission`'s state (the stored document, placement, status, deleted) as the truth | the journal's head, through the journal's API, `SubmissionJournal` (code, release E) | R1: the write appends first, the row still filled for 6.5.10; R2: the row stops once 6.5.10 is out of the rollback window | parity: each head equals its row (integrity check 11b to 11d; 68,907 of 68,907 on staging); uploads against 6.5.10; an R2-to-R1 drill | R1 (step 3) and R2 (step 5); the columns dropped at R3 (step 10), with the pre-journal `last_modified_by` logins, which are not kept (owner, 2026-12-07) |
| Revisions' copies of the submission's uids, codes and labels | A3's placement by id, no team copy (owner, N46) | R1 | parity on the kept fields | new revisions from R1 (step 3); whether stored revisions are rewritten, the journal's design note decides ([the journal's shape](../features/submissions/README.md#the-journals-shape)) |
| The phone format as stored state | the canonical format | N4 settled; legacy data that doesn't map fixed, migrated or retired; edge translation; hold | every head converted; the cleanup's counts | C (step 6). The phone format stays the installed phones' upload contract, at the edge (below) |
| The old analytics: tall, events, `analytics.dim_*`, `etl_runs`, the ETL; schema `pivot`, `pivot_manifest`, `canonical_element_config`, `PivotController`; `canonical_element` and its generator | none decided: what DataRun's reports read waits on the owner's answer | the owner is certain (owner, 2026-12-07, N63: "can stay untill i am sure"; 2026-12-06, N58(4)). Until then they stay, never shape the core, and adapt or do without (N63). The target is that they reach the core only through `CurrentSubmissionReader` (approved design, N63); today the core still writes to them: the outbox insert and the `canonical_element` write, rows below | the route-use record for the pivot route; nothing else measures their readers | R3 (step 10) at the earliest, on the owner's certainty |
| The outbox: `outbox`, `outbox_processing`, the claim loop in `etl` | none: it retires with the old analytics, its only consumer (N59, 2026-12-06: the owner's belief that "no one is dependant on it except the analytics", and engineering's answer; the approved design's retirement section, N63) | its only consumer, the ETL, retires with the old analytics | its consumers (code: the ETL only) | with the old analytics (their row above) |
| The outbox insert: the write path writes an outbox row beside each revision, in the change's transaction ([`DefaultDataSubmissionService.java:146-149`](../../src/main/java/org/nmcpye/datarun/jpa/datasubmission/service/DefaultDataSubmissionService.java#L146-L149)), a link from the core to the old analytics against the target above | none decided | the outbox retires (its row above) | the outbox's consumers (code: the ETL only) | with the outbox; not yet planned |
| The `canonical_element` write: publishing a form version runs the element generator in the same call ([`DataTemplateInstanceServiceImpl.java:144`](../../src/main/java/org/nmcpye/datarun/jpa/datatemplate/service/DataTemplateInstanceServiceImpl.java#L144); under Exceptions), a link from the core to the old analytics against the target above | none | `canonical_element` goes, with the old analytics (their row above) | — | with the old analytics; not yet planned |
| The feed: [`submission.feed`](../../src/main/java/org/nmcpye/datarun/submission/feed/) and its publisher, schemas `feed` and `feed_ops`, the switch `submission-feed`, the admin route `/management/feedpublication` | none: reads come from the journal, and a read model only on measured need (owner, 2026-12-07, in the approved design) | parked (approved design, N63): it retires unless a measured need appears; the owner's question about DataRun's reports decides ([submissions](../features/submissions/README.md#open-for-the-owner)) | the owner's answer; a need the journal is measured not to meet | not yet planned |
| The old analytics' adapter's ids-to-uids statement and its row fields (`CurrentSubmissionReader`, `LegacyRowFields`) | none: the old analytics retire, or read by id and do without (N58(4)) | the old analytics retire, or the owner decides they do without; R2 moves the capture times into converted items | `scripts/ops/old-analytics-journal-reads.sql`: its R3 lines | with the old analytics, R3 (step 10) at the earliest |
| The journal's legacy edge: `ItemReader`'s uid statements, which read schema-0 items' stored uids and the identity record's form uid into ids | schema-1 items, by id; the identity's form by id | R2 converts every item, once 6.5.10 and E are out of the rollback window; the identity record gets its form id | R2's checks: every item at schema 1 or later, each equal to what this edge reads from its archived original | R2 (step 5); the legacy columns at R3 |
| The journal's gap repair, which read outbox rows without a version | none | no pre-journal image (6.5.5 or earlier) is a rollback target: holds since 6.5.10 | the release notes' rollback target | release E (step 1), from the changelog; its rows stay in `databasechangelog`, and `journal.outbox_watermark`, which it alone wrote, goes at R3. 6.5.10 still runs it on a rollback to it, on E's schema (`SubmissionRevisionItemsMigrationIT`) |
| The outbox's `payload` copy; `canonical_element_anchor`, `outbox_event` | none | none: no code reads them (code, above) | — | to go without waiting for the owner's certainty (N56's answer, 2026-12-05; N58); not yet planned |
| `error_event` | GlitchTip and logs (owner, N8, N17) | none: unwritten since 6.5.5 | — | decided: dropped in a release after 6.5.5 (N8); not yet planned |
| G0's routes and ids: the legacy `bulk` upload, `MigrationRepeatIdGenerator`, and `/api/custom/**` (G0's metadata sync; the admin's tool) | `bulk?referenceVersion=1`; `/api/v1`, the same handlers | apps 5.2 and 5.3 gone, behind the owner's minimum-app-version decision (pending; N10); the admin's tool on `/api/v1` | `X-App-Version` (sent from 6.1.0), `user_last_seen`, the route-use record by user agent | not yet planned |
| The v1 submission reads: `/objects`, the inherited list, `/byLastModified`, `POST /query`, `GET /{id}` | none for phones: 6.x never downloads, and G0 is safe on an empty page (measured in the mobile code, N61) | decided (owner, 2026-12-06, N61): the admin is told | goldens (the deliberate `/objects` change); the route-use record | step 2: `/objects` answers an empty page to everyone; the other four are removed. Not yet built |
| The v1 admin delete | review's `:delete` | `:delete` on, and its callers moved (review spec §12) | the route-use record | after step 9; not yet planned |
| The held-upload and go-live admin routes (v1) | the operations room's v2 version over the same commands (owner, N55) | it covers the v1 route | the route-use record | not yet planned |
| Phone uploads: `bulk?referenceVersion=1`, `bulk/practice` | the new app's submission contract, in the canonical format (step 8's track) | installed phones below the owner's minimum app version are gone (his decision, pending) | `X-App-Version`, `user_last_seen`, the route-use record | not yet planned |
| Sync: assignments, forms, form templates and versions | the sync contract (step 8): the work interface, then the new app's contracts | the same gate | the same | not yet planned |
| Reference lists: `reference_entry` and its route | the vision's register piece (an agent recommendation the owner approved, 2026-11-23) | — | — | not yet planned |
| Form definitions: `data_element` and its authoring role | a field's stable identity, settled by N4 before step C | — | — | not yet planned |
| `assignment.path` and `assignment.level` | none: deprecated, no code reads or writes them (code, 6.5.9: mapped read-only, [`Assignment.java:79-89`](../../src/main/java/org/nmcpye/datarun/jpa/assignment/Assignment.java#L79-L89)) | no rollback target maps them | the release notes' rollback target | decided: dropped after the rollback window (owner, 2026-11-30, N50: "deprecated, to be removed"; the timing is engineering's, N50's check); not yet planned |
| Configuration (`assignment`, `team`, `team_user`, `team_managed_teams`, org units, `activity`) and the per-request access snapshot | the access model, [`access-scope`](../features/access-scope/CONTEXT.md): decision B's lines (owner, N51); role lines first, in step 4. *Superseded 2026-12-08 (N69): capabilities granted in a scope, designed in the access design note; no role lines* | not yet planned | — | not yet planned |
| Inherited generic routes and the query language, beyond submissions | domain routes, or removal | each route's callers gone | the route-use record | not yet planned |
| Login, refresh and profile; `CurrentUserProfileV1`'s legacy fields | none planned | — | — | not yet planned |
| v1 errors (`ErrorCode` text) | RFC 9457 problems, in v2 (code) | v1's callers gone | — | not yet planned |
| uids | ids, the uid staying only as installed phones' alias: engineering's id plan, which the owner accepted in full on 2026-11-24 (N6: no DHIS2 exchange is needed) | installed phones retired, behind the gate | G2 in `NewCodeSeamsTest` keeps uids out of new code (code); the route-use record | not yet planned |
| Login as identity: `created_by`, `last_modified_by`, held uploads' logins | user ids (code, 6.5.10: the creator, the uploader, the decider) | — | — | the pre-journal `last_modified_by` logins at R3 (step 10; owner, 2026-12-07); the rest not yet planned |

## Gaps

Submission review (`docs/features/submission-review/spec.md`) needs these; the feed built parts of 1 and 4, the rest is not built.

| # | Need | Systems of record | Seam to build | Today |
| --- | --- | --- | --- | --- |
| 1 | View and history: submissions by id, and their revisions | `data_submission`, journal | `StoredSubmissionJdbcReader` (built: by id and in batches), its heads and creation facts read through the journal's API (`SubmissionJournal`), so only the journal package names `journal.submission_revision` (`SubmissionWriteOwnershipTest`'s `NAMED_IN`, [`:124`](../../src/test/java/org/nmcpye/datarun/SubmissionWriteOwnershipTest.java#L124)); the journal package's reads of a page of revisions with their states, still to add. Search reads no system of record: it reads the feed's tables, new code (spec §3.1). Superseded 2026-12-07 (N63): search reads the journal's heads in the canonical format, after step C | the journal's API reads accepted revisions with their states by id (`SubmissionJournal.revisions`); conflict detection is its first reader |
| 2 | Values typed for a form named by id; edits written back | form definitions | the read by form id is built (`FormDefinitionJdbcReader.read`); the write direction (field id and row id to the stored place), in `submission.normalized`, still to add. Superseded 2026-12-07 (N63): changes come after step C, in the canonical format, so no write direction is built | no write direction |
| 3 | Edits, moves, splits, deletes and restores | `data_submission`, journal | write-path commands for new code: `SubmissionCommand` variants keyed by submission id, with domain types and the journal's reason and detail, run in v2's idempotent transaction, answering a result of their own | every variant carries a client contract or a uid |
| 4 | A move's destination rules; a search's area; names of activities, teams and places | configuration | `PlacementJdbcResolver` (built: uids to ids); an assignment's forms and deleted state, a place's descendants on the current map, and names by id, still to add. Who may review is the access model's role lines, new code in schema `access` (spec §8), never this seam or the access snapshot | entities and v1 DTOs keyed by uid; the snapshot in uids |
| 5 | View's entries; history's actor names | `reference_entry`, `app_user` | small readers by id | `ReferenceEntryJdbcResolver` (built: entries' ids by uid or id, for the feed's values); `UserJdbcResolver` (built: a login to a user id, for `Username` values); readers by id still to add |
