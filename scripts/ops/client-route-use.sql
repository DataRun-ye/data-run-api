-- Client route use: which client signatures call which routes, to read before an installed client contract is retired
-- behind a version gate. Read-only. It prints counts, user ids, route patterns, user agents and app versions; never a
-- login or a name, and it joins no other table.
--
-- public.client_route_use holds one row per user id, route family and user agent, with first_seen, last_seen,
-- request_count and the latest X-App-Version (app_version):
--   - route_family is the method and the route pattern MVC matched, for example GET /api/v1/assignments/{uid}. A
--     request no route matched shows as its method, at most three path segments with ids replaced by {id}, and
--     "(no route matched)": an old client calling a removed route.
--   - user_agent is '' when the request sent none, as the admin's C# tool does. A Flutter app's user agent carries its
--     Dart SDK version, which maps to app releases; app_version comes from apps 6.1.0 and later.
--   - request_count counts every request since first_seen, so a window tells which rows were last seen in it, never
--     how many requests fell in it.
--   - Only requests with an account are recorded, and never the routes under /management.
--
-- Run it alone with psql, for example: psql -X -v ON_ERROR_STOP=1 -f scripts/ops/client-route-use.sql <database>
-- One read-only transaction with small limits, ended by ROLLBACK. The table holds tens of thousands of rows at most,
-- so each query is one scan of it.

\set QUIET on
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL work_mem = '8MB';
SET LOCAL max_parallel_workers_per_gather = 0;
SET LOCAL statement_timeout = '1min';
SET LOCAL lock_timeout = '5s';
SET LOCAL idle_in_transaction_session_timeout = '2min';
\set QUIET off

\echo '1. Route families by user agent and app version, last seen in the last 30 and 90 days'
SELECT route_family,
       user_agent,
       coalesce(app_version, '') AS app_version,
       count(DISTINCT user_id) FILTER (WHERE last_seen >= now() - interval '30 days') AS users_30d,
       count(DISTINCT user_id) AS users_90d,
       sum(request_count) AS requests_since_first_seen,
       min(first_seen) AS first_seen,
       max(last_seen) AS last_seen
FROM public.client_route_use
WHERE last_seen >= now() - interval '90 days'
GROUP BY route_family, user_agent, app_version
ORDER BY route_family, user_agent, app_version;

\echo '2. Users per user agent'
SELECT user_agent,
       count(DISTINCT user_id) FILTER (WHERE last_seen >= now() - interval '30 days') AS users_30d,
       count(DISTINCT user_id) FILTER (WHERE last_seen >= now() - interval '90 days') AS users_90d,
       count(DISTINCT user_id) AS users_since_recording_began,
       count(DISTINCT route_family) AS route_families,
       sum(request_count) AS requests_since_first_seen,
       max(last_seen) AS last_seen
FROM public.client_route_use
GROUP BY user_agent
ORDER BY users_30d DESC, users_since_recording_began DESC, user_agent;

\echo '3. Routes called with no user agent (the admin''s C# tool sends none)'
SELECT user_id,
       route_family,
       coalesce(app_version, '') AS app_version,
       request_count,
       first_seen,
       last_seen
FROM public.client_route_use
WHERE user_agent = ''
ORDER BY last_seen DESC, user_id, route_family;

\set QUIET on
ROLLBACK;
