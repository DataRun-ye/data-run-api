-- Check 13: the team, org unit and activity a submission copies, against its assignment's.
--
-- Every upload copies its assignment's team, org unit and activity into the submission (team_uid, org_unit_uid,
-- activity_uid), and an assignment that has been used keeps them (AssignmentScopeGuard, E1124), because the published
-- feed reads them from the assignment. The API keeps the two equal by construction (AssignmentLock: an admin save and an
-- upload of the same assignment wait for each other), so a submission whose copy differs from its assignment's shows a
-- move made with SQL outside the API, or a lock that stopped working. 13a should stay 0; every line read 0 on the
-- staging database on 2026-11-27, when the guard was built. Deleted submissions count: they keep their assignment too.
--
-- Cost: one pass over data_submission, each submission joined to its assignment by uid (the unique key) and to the
-- assignment's team, org unit and activity by id; 0.4 s for 66,772 submissions on staging, 2026-11-27.
SELECT kv.key, kv.n, kv.label
FROM (
    SELECT count(*) FILTER (WHERE a.id IS NOT NULL
                              AND (t.uid IS DISTINCT FROM s.team_uid
                                   OR o.uid IS DISTINCT FROM s.org_unit_uid
                                   OR c.uid IS DISTINCT FROM s.activity_uid)) AS differs,
           count(*) FILTER (WHERE a.id IS NOT NULL AND t.uid IS DISTINCT FROM s.team_uid) AS team,
           count(*) FILTER (WHERE a.id IS NOT NULL AND o.uid IS DISTINCT FROM s.org_unit_uid) AS org_unit,
           count(*) FILTER (WHERE a.id IS NOT NULL AND c.uid IS DISTINCT FROM s.activity_uid) AS activity,
           count(*) FILTER (WHERE a.id IS NULL) AS no_assignment
    FROM data_submission s
    LEFT JOIN assignment a ON a.uid = s.assignment_uid
    LEFT JOIN team t ON t.id = a.team_id
    LEFT JOIN org_unit o ON o.id = a.org_unit_id
    LEFT JOIN activity c ON c.id = a.activity_id
) x
CROSS JOIN LATERAL (VALUES
    ('13a', x.differs, 'submissions whose copied team, org unit or activity differs from their assignment''s'),
    ('13b', x.team, 'submissions whose copied team differs from their assignment''s'),
    ('13c', x.org_unit, 'submissions whose copied org unit differs from their assignment''s'),
    ('13d', x.activity, 'submissions whose copied activity differs from their assignment''s'),
    ('13e', x.no_assignment, 'submissions whose assignment uid names no assignment, or none (reference)')
) AS kv(key, n, label);
