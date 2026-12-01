-- Client route use: which client signatures call which routes, to read before an installed client contract is retired
-- behind a version gate. Read-only. It prints counts, user ids, route patterns, handler method names, user agents and
-- app versions; never a login or a name, and it joins no other table.
--
-- telemetry.client_route_use holds one row per user id, route family and user agent, with first_seen, last_seen,
-- request_count and the latest X-App-Version (app_version):
--   - route_family is the method and the route pattern MVC matched, then ' #' and the name of the handler method MVC
--     called, for example POST /api/v1/dataSubmission/bulk #saveAll (the legacy upload) and
--     POST /api/v1/dataSubmission/bulk #saveVersionedUpload (the upload with referenceVersion=1): two handlers on one
--     path are two contracts. A request no route matched shows as its method, its first two path segments and, only
--     after a version, custom or admin, its third, ids replaced by {id}, then "(no route matched)", with no handler:
--     an old client calling a removed route. It also covers requests on live routes that MVC refuses before any
--     handler, with no pattern recorded: a method the route does not take (405), an Accept it cannot produce (406), a
--     Content-Type it cannot read (415), and the OPTIONS MVC answers itself for a live route.
--   - This report splits a route family into its route (method and pattern) and its handler, and groups by route,
--     summing the route's handlers; query 2 shows them apart. A renamed handler method starts a new row in the table,
--     and its route sums the old row and the new one.
--   - user_agent is '' when the request sent none, as the admin's C# tool does. A Flutter app's user agent carries its
--     Dart SDK version, which maps to app releases; app_version comes from apps 6.1.0 and later.
--   - request_count counts every request since first_seen, so a window tells which rows were last seen in it, never
--     how many requests fell in it.
--   - A row not seen for 800 days is deleted, daily, so nothing here goes back further than 800 days.
--
-- What never shows here, so its absence proves nothing:
--   - Requests without an account: the sign-in (POST /api/v1/authenticate), the token refresh (POST /api/v1/refresh)
--     and the sign-in status (GET /api/v1/authenticate, and the legacy GET /api/authenticate). Before either the
--     sign-in or the refresh is retired, their
--     callers need another source, such as the proxy's logs.
--   - Requests the security chain refuses before the application (a bad or missing token, a URL rule's 401 or 403, a
--     path outside the API), and the routes under /management.
--   - Up to one flush window, 2 minutes by default, of requests at each restart: the buffer is in memory.
--   - Requests past the buffer's limits (10,000 keys, 100 new keys per user per window) and those whose recording
--     failed in the filter: each flush counts them in one WARN line of the application's log, not here.
--
-- Run it alone with psql, for example: psql -X -v ON_ERROR_STOP=1 -f scripts/ops/client-route-use.sql <database>
-- One read-only transaction with small limits, ended by ROLLBACK. Each query is one or two scans of the table.

\set QUIET on
BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;
SET LOCAL work_mem = '8MB';
SET LOCAL max_parallel_workers_per_gather = 0;
SET LOCAL statement_timeout = '1min';
SET LOCAL lock_timeout = '5s';
SET LOCAL idle_in_transaction_session_timeout = '2min';
\set QUIET off

\echo '1. Routes by user agent and app version, every row kept (800 days), their handler methods summed'
SELECT split_part(route_family, ' #', 1) AS route,
       string_agg(DISTINCT split_part(route_family, ' #', 2), ' ' ORDER BY split_part(route_family, ' #', 2))
           AS handlers,
       user_agent,
       coalesce(app_version, '') AS app_version,
       count(DISTINCT user_id) FILTER (WHERE last_seen >= now() - interval '30 days') AS users_30d,
       count(DISTINCT user_id) FILTER (WHERE last_seen >= now() - interval '90 days') AS users_90d,
       count(DISTINCT user_id) AS users_800d,
       sum(request_count) AS requests_since_first_seen,
       min(first_seen) AS first_seen,
       max(last_seen) AS last_seen
FROM telemetry.client_route_use
GROUP BY split_part(route_family, ' #', 1), user_agent, app_version
ORDER BY route, user_agent, app_version;

\echo '2. Routes with more than one handler method, every row kept (800 days), one line per handler'
WITH recent AS (
    SELECT split_part(route_family, ' #', 1) AS route,
           split_part(route_family, ' #', 2) AS handler,
           user_id, user_agent, app_version, first_seen, last_seen, request_count
    FROM telemetry.client_route_use
)
SELECT route,
       handler,
       user_agent,
       coalesce(app_version, '') AS app_version,
       count(DISTINCT user_id) FILTER (WHERE last_seen >= now() - interval '30 days') AS users_30d,
       count(DISTINCT user_id) FILTER (WHERE last_seen >= now() - interval '90 days') AS users_90d,
       count(DISTINCT user_id) AS users_800d,
       sum(request_count) AS requests_since_first_seen,
       min(first_seen) AS first_seen,
       max(last_seen) AS last_seen
FROM recent
WHERE route IN (SELECT route FROM recent GROUP BY route HAVING count(DISTINCT handler) > 1)
GROUP BY route, handler, user_agent, app_version
ORDER BY route, handler, user_agent, app_version;

\echo '3. Users per user agent'
SELECT user_agent,
       count(DISTINCT user_id) FILTER (WHERE last_seen >= now() - interval '30 days') AS users_30d,
       count(DISTINCT user_id) FILTER (WHERE last_seen >= now() - interval '90 days') AS users_90d,
       count(DISTINCT user_id) AS users_800d,
       count(DISTINCT split_part(route_family, ' #', 1)) AS routes,
       sum(request_count) AS requests_since_first_seen,
       max(last_seen) AS last_seen
FROM telemetry.client_route_use
GROUP BY user_agent
ORDER BY users_30d DESC, users_800d DESC, user_agent;

\echo '4. Routes called with no user agent (the admin''s C# tool sends none)'
SELECT user_id,
       split_part(route_family, ' #', 1) AS route,
       split_part(route_family, ' #', 2) AS handler,
       coalesce(app_version, '') AS app_version,
       request_count,
       first_seen,
       last_seen
FROM telemetry.client_route_use
WHERE user_agent = ''
ORDER BY last_seen DESC, user_id, route_family;

\set QUIET on
ROLLBACK;
