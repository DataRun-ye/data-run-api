-- The old analytics' reads through the journal's API (release E), and what R3 changes for them: counts only, never a
-- value. Read-only; run it in a read-only transaction with the integrity check's settings, one heavy job at a time:
--
--   BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;
--   SET LOCAL statement_timeout = '5min'; SET LOCAL work_mem = '8MB'; SET LOCAL max_parallel_workers_per_gather = 0;
--   \i scripts/ops/old-analytics-journal-reads.sql
--   ROLLBACK;
--
-- It reads each submission's head (its newest revision) and its row, and works on 6.5.10's schema and on E's: every
-- item there is an accepted revision.
--
-- E: the old analytics' adapter (CurrentSubmissionReader) reads the head through the journal's API, which turns the
-- uids a head stores into ids, and turns them back into uids; the team is the assignment's (decision A3). Its output
-- is what it was wherever each stored uid names its row and the head's team copy is its assignment's team. Each E
-- line counts the submissions whose ETL rows would change at their next projection:
--   e1 the form uid on the row names no form: no form, so no field definitions, so no tall or event rows
--   e2 to e5 the form version, assignment, activity or org unit uid on the head names no row: that uid becomes empty,
--      and for the assignment, the team too
--   e6 the head's team copy differs from its assignment's team: the assignment's is written
-- The row's placement and team uids are NOT NULL, so every head names each of them.
--
-- R3: the adapter reads two fields from the row because the journal does not carry them for older submissions (the
-- review's decision on E4): the creator's login and the start of filling the form. When the row's columns go, the
-- old analytics read the creator by id and the capture times from converted items, or do without (owner, N58(4)).
-- Each R3 line counts the submissions whose ETL rows would change then:
--   r1 no creator id: no creator
--   r2 a creator id whose login is not the stored creator login (case included)
--   r3 no start time on the row; r4 no end time on the row
WITH head AS (
    SELECT s.id, s.template_uid, s.created_by, s.created_by_user_id, s.start_entry_time, s.finished_entry_time,
           r.metadata ->> 'template_version_uid' AS form_version_uid,
           r.metadata ->> 'assignment_uid'       AS assignment_uid,
           r.metadata ->> 'activity_uid'         AS activity_uid,
           r.metadata ->> 'org_unit_uid'         AS org_unit_uid,
           r.metadata ->> 'team_uid'             AS team_uid
    FROM data_submission s
    JOIN LATERAL (SELECT x.metadata FROM journal.submission_revision x
                  WHERE x.submission_id = s.id
                  ORDER BY x.version DESC
                  LIMIT 1) r ON true
),
resolved AS (
    SELECT h.*,
           (SELECT t.id FROM data_template t WHERE t.uid = h.template_uid)            AS form_id,
           (SELECT v.id FROM data_template_version v WHERE v.uid = h.form_version_uid) AS form_version_id,
           a.id AS assignment_id, (SELECT tm.uid FROM team tm WHERE tm.id = a.team_id) AS assignment_team_uid,
           (SELECT c.id FROM activity c WHERE c.uid = h.activity_uid)                 AS activity_id,
           (SELECT o.id FROM org_unit o WHERE o.uid = h.org_unit_uid)                 AS org_unit_id,
           (SELECT u.login FROM app_user u WHERE u.id = h.created_by_user_id)         AS creator_login
    FROM head h
    LEFT JOIN assignment a ON a.uid = h.assignment_uid
),
counts AS (
    SELECT count(*) FILTER (WHERE template_uid IS NOT NULL AND form_id IS NULL)                  AS e1,
           count(*) FILTER (WHERE form_version_uid IS NOT NULL AND form_version_id IS NULL)      AS e2,
           count(*) FILTER (WHERE assignment_uid IS NOT NULL AND assignment_id IS NULL)          AS e3,
           count(*) FILTER (WHERE activity_uid IS NOT NULL AND activity_id IS NULL)              AS e4,
           count(*) FILTER (WHERE org_unit_uid IS NOT NULL AND org_unit_id IS NULL)              AS e5,
           count(*) FILTER (WHERE team_uid IS NOT NULL AND assignment_id IS NOT NULL
                              AND team_uid IS DISTINCT FROM assignment_team_uid)                AS e6,
           count(*) FILTER (WHERE created_by_user_id IS NULL)                                    AS r1,
           count(*) FILTER (WHERE created_by_user_id IS NOT NULL
                              AND creator_login IS DISTINCT FROM created_by)                     AS r2,
           count(*) FILTER (WHERE start_entry_time IS NULL)                                      AS r3,
           count(*) FILTER (WHERE finished_entry_time IS NULL)                                   AS r4,
           count(*)                                                                              AS heads
    FROM resolved
)
SELECT kv.key, kv.n, kv.label
FROM counts c
CROSS JOIN LATERAL (VALUES
    ('e1', c.e1, 'E: form uid naming no form (no ETL rows at all)'),
    ('e2', c.e2, 'E: head form version uid naming no version'),
    ('e3', c.e3, 'E: head assignment uid naming no assignment (its team lost too)'),
    ('e4', c.e4, 'E: head activity uid naming no activity'),
    ('e5', c.e5, 'E: head org unit uid naming no org unit'),
    ('e6', c.e6, 'E: head team copy differing from its assignment''s team'),
    ('r1', c.r1, 'R3: no creator id'),
    ('r2', c.r2, 'R3: creator id whose login is not the stored creator login'),
    ('r3', c.r3, 'R3: no start time on the row'),
    ('r4', c.r4, 'R3: no end time on the row'),
    ('total', c.heads, 'submissions with a head (reference)')
) AS kv(key, n, label);
