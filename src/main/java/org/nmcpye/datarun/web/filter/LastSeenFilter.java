package org.nmcpye.datarun.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.nmcpye.datarun.clientrouteuse.ClientRouteUseService;
import org.nmcpye.datarun.jpa.user.service.LastSeenService;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads what a request says about its client. The app version a phone reports goes into the request's log context
 * ({@link RequestIdFilter#MDC_APP_VERSION_KEY}) while the request runs, signed in or not. For an authenticated request
 * it is also recorded in memory, for two records:
 * <ul>
 *   <li>the account's last visit, with the app version a phone reports and the {@code referenceVersion} of its last
 *       assignments sync ({@link LastSeenService});</li>
 *   <li>the route the client called, with its user agent and app version ({@link ClientRouteUseService}): the user is
 *       read before the chain, the route after it, once MVC has matched the request.</li>
 * </ul>
 * Neither record can affect the request: a failure in either is swallowed.
 */
@Component
@RequiredArgsConstructor
public class LastSeenFilter extends OncePerRequestFilter {

    static final String APP_VERSION_HEADER = "X-App-Version";
    /** Marks a route family recorded for a request no route matched. */
    static final String NO_ROUTE = " (no route matched)";
    /** Comes before the name of the handler method MVC called, at the end of a route family. */
    static final String HANDLER = " #";
    private static final String ASSIGNMENTS_SYNC_PATH = "/assignments/forms";
    private static final Pattern APP_VERSION = Pattern.compile("[0-9A-Za-z.+_-]{1,32}");
    /** The static resources' catch-all, which MVC falls back to when no route matches. */
    private static final String CATCH_ALL = "/**";
    private static final Pattern METHOD = Pattern.compile("[A-Za-z]{1,16}");
    private static final int PREFIX_SEGMENTS = 3;
    private static final Pattern API_VERSION = Pattern.compile("v[0-9]{1,3}");
    private static final Pattern WORD = Pattern.compile("[A-Za-z][A-Za-z_-]{0,63}");
    private static final Pattern UID_LETTERS = Pattern.compile("[A-Za-z]{11}");
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F]");

    private final LastSeenService lastSeenService;
    private final ClientRouteUseService clientRouteUse;

    // Skip static resources to save processing
    private static final Set<String> IGNORED_EXTENSIONS = Set.of(
        ".css", ".js", ".png", ".jpg", ".gif", ".ico", ".svg", ".woff", ".woff2", ".ttf"
    );

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().toLowerCase();
        // Ignore static files
        if (path.contains(".")) {
            String ext = path.substring(path.lastIndexOf('.'));
            if (IGNORED_EXTENSIONS.contains(ext)) return true;
        }
        // Ignore actuator endpoints or heartbeats
        if (path.startsWith("/management") || path.startsWith("/actuator")) return true;

        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {

        String appVersion = appVersion(request);
        if (appVersion != null) {
            MDC.put(RequestIdFilter.MDC_APP_VERSION_KEY, appVersion);
        }
        try {
            recordAndContinue(request, response, chain, appVersion);
        } finally {
            MDC.remove(RequestIdFilter.MDC_APP_VERSION_KEY);
        }
    }

    private void recordAndContinue(HttpServletRequest request, HttpServletResponse response, FilterChain chain,
                                   String appVersion) throws ServletException, IOException {
        String userId = null;
        Instant now = null;
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            // Check if authenticated (and not anonymous)
            if (auth != null && auth.isAuthenticated() &&
                auth.getPrincipal() instanceof CurrentUserDetails userDetails) {

                userId = userDetails.getId();
                now = Instant.now();
                // No DB call here, just a fast map put
                lastSeenService.touch(userId, now, appVersion, referenceVersion(request));
            }
        } catch (Exception e) {
            // Fail silently so user experience isn't affected by logging logic; counted, reported at the next flush
            clientRouteUse.countFilterFailure();
        }

        try {
            chain.doFilter(request, response);
        } finally {
            if (userId != null) {
                recordRouteUse(request, userId, now);
            }
        }
    }

    /** After the chain, once MVC has matched the request; like the last visit, a failure is swallowed. */
    private void recordRouteUse(HttpServletRequest request, String userId, Instant at) {
        try {
            clientRouteUse.record(userId, routeFamily(request), userAgent(request), appVersion(request), at);
        } catch (Exception e) {
            // Telemetry: never let it reach the request; counted, reported at the next flush
            clientRouteUse.countFilterFailure();
        }
    }

    /**
     * The app version a phone reports (app 6.1.0+), if well formed: a shape that goes into a log line as it is, and
     * that no login takes.
     */
    static String appVersion(HttpServletRequest request) {
        String value = request.getHeader(APP_VERSION_HEADER);
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return APP_VERSION.matcher(trimmed).matches() ? trimmed : null;
    }

    /**
     * On the app's assignments sync, the {@code referenceVersion} it asked for
     * (0 when absent: apps before 6.0.2); null for every other request.
     */
    static Integer referenceVersion(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path == null || !path.toLowerCase(Locale.ROOT).endsWith(ASSIGNMENTS_SYNC_PATH)) {
            return null;
        }
        String value = request.getParameter("referenceVersion");
        if (value == null || value.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * The method and the route pattern MVC matched, read after the chain, then, when MVC called a handler method,
     * {@value #HANDLER} and the method's name: {@code POST /api/v1/dataSubmission/bulk #saveVersionedUpload}. Two
     * handlers on one path are two contracts, so they are two route families: the legacy upload ({@code saveAll}) and
     * the one with {@code referenceVersion=1} ({@code saveVersionedUpload}). A renamed handler method therefore starts
     * a new row; the report ({@code scripts/ops/client-route-use.sql}) groups by route pattern, so a pattern's handlers
     * can be summed. A route served by anything other than a handler method is its method and pattern alone.
     * <p>
     * For a request no route matched, so that an old client calling a removed route shows up without an id being
     * stored: the method, at most the first three path segments as {@link #pathPrefix} keeps them, and
     * {@value #NO_ROUTE}, which keeps it apart from a route of the same prefix.
     */
    static String routeFamily(HttpServletRequest request) {
        String method = request.getMethod();
        String family = (method != null && METHOD.matcher(method).matches() ? method : "OTHER") + " ";
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern != null && !CATCH_ALL.equals(pattern.toString())) {
            family += pattern;
            if (request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod handler) {
                family += HANDLER + handler.getMethod().getName();
            }
        } else {
            family += pathPrefix(request) + NO_ROUTE;
        }
        return truncate(family, ClientRouteUseService.ROUTE_FAMILY_LENGTH);
    }

    /**
     * At most the first three segments of the path within the application, an id-shaped one as {@code {id}}. The third
     * is kept only after an API version, {@code custom} or {@code admin} ({@code /api/v1/assignments}), where it names
     * a resource. After anything else it is a resource's id or key ({@code /api/teams/{uid}},
     * {@code /api/users/{login}}), so it is {@code {id}} whatever its shape: a value in that place is never stored.
     */
    static String pathPrefix(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path == null) {
            return "/";
        }
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        List<String> kept = new ArrayList<>(PREFIX_SEGMENTS);
        for (String segment : path.split("/")) {
            if (kept.size() == PREFIX_SEGMENTS) {
                break;
            }
            if (segment.isEmpty()) {
                continue;
            }
            int parameters = segment.indexOf(';');
            String name = parameters >= 0 ? segment.substring(0, parameters) : segment;
            boolean names = kept.size() < 2 || namesResources(kept.get(1));
            kept.add(names && !looksLikeId(name) ? name : "{id}");
        }
        return "/" + String.join("/", kept);
    }

    /** A second segment after which the third names a resource: an API version, {@code custom} or {@code admin}. */
    private static boolean namesResources(String segment) {
        return API_VERSION.matcher(segment).matches() || segment.equals("custom") || segment.equals("admin");
    }

    /**
     * A segment is kept only when it is an API version ({@code v1}) or a word (letters, then letters, {@code -} or
     * {@code _}) without a uid's shape, which is 11 letters with a capital among them. Anything else is taken for an
     * id: digits, a dot, an escape or an {@code @}, and a word too long for a route.
     */
    static boolean looksLikeId(String segment) {
        if (API_VERSION.matcher(segment).matches()) {
            return false;
        }
        if (!WORD.matcher(segment).matches()) {
            return true;
        }
        return UID_LETTERS.matcher(segment).matches() && !segment.equals(segment.toLowerCase(Locale.ROOT));
    }

    /**
     * The client signature: the {@code User-Agent} without its control characters, at most 256 characters; empty when
     * the request sent none, as the admin's C# tool does, so that it can sit in the record's key.
     */
    static String userAgent(HttpServletRequest request) {
        String value = request.getHeader(HttpHeaders.USER_AGENT);
        if (value == null) {
            return "";
        }
        return truncate(CONTROL.matcher(value).replaceAll("").strip(), ClientRouteUseService.USER_AGENT_LENGTH);
    }

    /** At most {@code limit} characters, never splitting a surrogate pair. */
    static String truncate(String value, int limit) {
        if (value.length() <= limit) {
            return value;
        }
        int end = Character.isHighSurrogate(value.charAt(limit - 1)) ? limit - 1 : limit;
        return value.substring(0, end);
    }
}
