package org.nmcpye.datarun.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.clientrouteuse.ClientRouteUseService;
import org.nmcpye.datarun.jpa.user.service.LastSeenService;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LastSeenFilterTest {

    private static final String DART = "Dart/3.5 (dart:io)";

    private final LastSeenService lastSeenService = mock(LastSeenService.class);
    private final ClientRouteUseService clientRouteUse = mock(ClientRouteUseService.class);
    private final LastSeenFilter filter = new LastSeenFilter(lastSeenService, clientRouteUse);

    @BeforeEach
    void signIn() {
        CurrentUserDetails user = mock(CurrentUserDetails.class);
        when(user.getId()).thenReturn("user000001");
        SecurityContextHolder.getContext().setAuthentication(
            new TestingAuthenticationToken(user, null, "ROLE_USER"));
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    /** What MVC does inside the chain: it matches a route and exposes its pattern on the request. */
    private static FilterChain matching(String pattern) {
        return (request, response) -> request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
    }

    /** ... and the handler that serves it: a controller method, or another kind of handler. */
    private static FilterChain matching(String pattern, Object handler) {
        return (request, response) -> {
            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
            request.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, handler);
        };
    }

    /** Stands for a controller with two handlers on one path, as the submission uploads have. */
    static class Uploads {
        public void saveAll() {
        }

        public void saveVersionedUpload() {
        }
    }

    private static HandlerMethod handler(String name) throws NoSuchMethodException {
        return new HandlerMethod(new Uploads(), Uploads.class.getMethod(name));
    }

    private static String routeFamily(String method, String path, String pattern) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        if (pattern != null) {
            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
        }
        return LastSeenFilter.routeFamily(request);
    }

    @Test
    void recordsAppVersionAndReferenceVersionOnTheAssignmentsSync() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/assignments/forms");
        request.setParameter("paged", "false");
        request.setParameter("referenceVersion", "1");
        request.addHeader("X-App-Version", "6.1.0+55");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(lastSeenService).touch(eq("user000001"), any(Instant.class), eq("6.1.0+55"), eq(1));
    }

    @Test
    void recordsZeroWhenAnOldAppSyncsAssignmentsWithoutReferenceVersion() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/assignments/forms");
        request.setParameter("paged", "false");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(lastSeenService).touch(eq("user000001"), any(Instant.class), isNull(), eq(0));
    }

    @Test
    void leavesReferenceVersionUnknownOnOtherRequests() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/myDetails");
        request.addHeader("X-App-Version", "6.1.0+55");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(lastSeenService).touch(eq("user000001"), any(Instant.class), eq("6.1.0+55"), isNull());
    }

    @Test
    void ignoresAMalformedAppVersion() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/myDetails");
        request.addHeader("X-App-Version", "6.1.0 <script>");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(lastSeenService).touch(eq("user000001"), any(Instant.class), isNull(), isNull());
        verify(clientRouteUse).record(eq("user000001"), anyString(), eq(""), isNull(), any(Instant.class));
    }

    // Client route use

    /** The chain also ends the request's security context, as the security filters do once they return. */
    @Test
    void recordsTheRouteMvcMatchedAfterTheChainForTheUserReadBeforeIt() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/assignments/aBcDeFgHiJ1");
        request.addHeader("User-Agent", DART);
        request.addHeader("X-App-Version", "6.1.2+60");

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/v1/assignments/{uid}");
            SecurityContextHolder.clearContext();
        });

        verify(clientRouteUse).record(eq("user000001"), eq("GET /api/v1/assignments/{uid}"), eq(DART),
            eq("6.1.2+60"), any(Instant.class));
    }

    @Test
    void recordsARequestNoRouteMatchedAsItsMethodAndFirstThreeSegmentsWithoutIds() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/dataSubmission/QkzBnRmDxTp/rows/7");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(clientRouteUse).record(eq("user000001"), eq("POST /api/dataSubmission/{id} (no route matched)"),
            eq(""), isNull(), any(Instant.class));
    }

    @Test
    void keepsWordsAndApiVersionsOfAnUnmatchedPathAndTakesAnythingElseForAnId() {
        assertThat(routeFamily("GET", "/api/v1/removedRoute/aBcDeFgHiJ1/rows", null))
            .as("only three segments").isEqualTo("GET /api/v1/removedRoute (no route matched)");
        assertThat(routeFamily("GET", "/api/custom/12345/teams", null))
            .as("digits").isEqualTo("GET /api/custom/{id} (no route matched)");
        assertThat(routeFamily("GET", "/api/xK3pQ9vLm2B", null))
            .as("a uid").isEqualTo("GET /api/{id} (no route matched)");
        assertThat(routeFamily("GET", "/api/QkzBnRmDxTp", null))
            .as("a uid of letters only").isEqualTo("GET /api/{id} (no route matched)");
        assertThat(routeFamily("GET", "/api/dataElement", null))
            .as("so is an 11-letter word with a capital").isEqualTo("GET /api/{id} (no route matched)");
        assertThat(routeFamily("GET", "/api/assignments", null))
            .as("but not one in lowercase").isEqualTo("GET /api/assignments (no route matched)");
        assertThat(routeFamily("GET", "/api/assignments/someone%40example", null))
            .as("an escape or an @").isEqualTo("GET /api/assignments/{id} (no route matched)");
        assertThat(routeFamily("GET", "/api/old-route;jsessionid=AB12", null))
            .as("path parameters dropped").isEqualTo("GET /api/old-route (no route matched)");
        assertThat(routeFamily("GET", "/api//v2/no_such_route", null))
            .as("empty segments skipped").isEqualTo("GET /api/v2/no_such_route (no route matched)");
        assertThat(routeFamily("GET", "/", null)).isEqualTo("GET / (no route matched)");
        assertThat(routeFamily("", "/api/x", null)).as("no method").isEqualTo("OTHER /api/x (no route matched)");
    }

    /**
     * The third segment names a resource only after a version, custom or admin; after a resource it is an id or a key,
     * so no shape of value there is stored, not even one a word would pass for.
     */
    @Test
    void neverStoresTheThirdSegmentAfterAResource() {
        assertThat(routeFamily("GET", "/api/teams/abcdefghijk", null))
            .as("a lowercase 11-letter value").isEqualTo("GET /api/teams/{id} (no route matched)");
        assertThat(routeFamily("GET", "/api/users/ahmedsaleh", null))
            .as("a letters-only login").isEqualTo("GET /api/users/{id} (no route matched)");
        assertThat(routeFamily("DELETE", "/api/admin-old/ahmedsaleh/x", null))
            .isEqualTo("DELETE /api/admin-old/{id} (no route matched)");
        assertThat(routeFamily("GET", "/api/v1/teams/ahmedsaleh", null))
            .as("after a version, the resource").isEqualTo("GET /api/v1/teams (no route matched)");
        assertThat(routeFamily("GET", "/api/custom/teams/ahmedsaleh", null))
            .as("after custom").isEqualTo("GET /api/custom/teams (no route matched)");
        assertThat(routeFamily("GET", "/api/admin/users/ahmedsaleh", null))
            .as("after admin").isEqualTo("GET /api/admin/users (no route matched)");
        assertThat(routeFamily("GET", "/api/{id}/ahmedsaleh", null))
            .as("after a replaced segment").isEqualTo("GET /api/{id}/{id} (no route matched)");
    }

    /** MVC falls back to the static resources' catch-all when no route matches; that is no route either. */
    @Test
    void takesTheStaticResourcesCatchAllForNoRoute() throws Exception {
        assertThat(routeFamily("GET", "/api/v1/removed/thing", "/**"))
            .isEqualTo("GET /api/v1/removed (no route matched)");
        assertThat(routeFamily("DELETE", "/api/v1/removed/thing", "/api/v1/removed/**"))
            .as("a route's own wildcard is its pattern").isEqualTo("DELETE /api/v1/removed/**");

        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/removed/thing"), new MockHttpServletResponse(),
            matching("/**", new ResourceHttpRequestHandler()));

        verify(clientRouteUse).record(eq("user000001"), eq("GET /api/v1/removed (no route matched)"), eq(""),
            isNull(), any(Instant.class));
    }

    /** Two handlers on one path are two contracts: the legacy upload, and the one with referenceVersion=1. */
    @Test
    void namesTheHandlerMethodMvcCalledAfterTheRoute() throws Exception {
        MockHttpServletRequest legacy = new MockHttpServletRequest("POST", "/api/v1/dataSubmission/bulk");
        MockHttpServletRequest versioned = new MockHttpServletRequest("POST", "/api/v1/dataSubmission/bulk");
        versioned.setParameter("referenceVersion", "1");

        filter.doFilter(legacy, new MockHttpServletResponse(),
            matching("/api/v1/dataSubmission/bulk", handler("saveAll")));
        filter.doFilter(versioned, new MockHttpServletResponse(),
            matching("/api/v1/dataSubmission/bulk", handler("saveVersionedUpload")));

        verify(clientRouteUse).record(eq("user000001"), eq("POST /api/v1/dataSubmission/bulk #saveAll"), eq(""),
            isNull(), any(Instant.class));
        verify(clientRouteUse).record(eq("user000001"), eq("POST /api/v1/dataSubmission/bulk #saveVersionedUpload"),
            eq(""), isNull(), any(Instant.class));
    }

    /** A route served by anything other than a controller method keeps its method and pattern alone. */
    @Test
    void recordsARouteWithoutAHandlerMethodAsItsMethodAndPattern() throws Exception {
        filter.doFilter(new MockHttpServletRequest("GET", "/webjars/lib/1.0/lib.min"), new MockHttpServletResponse(),
            matching("/webjars/**", new ResourceHttpRequestHandler()));

        verify(clientRouteUse).record(eq("user000001"), eq("GET /webjars/**"), eq(""), isNull(), any(Instant.class));
    }

    @Test
    void cutsTheUserAgentTo256CharactersWithoutItsControlCharacters() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/myDetails");
        request.addHeader("User-Agent", " python-requests/2.31.0\u0000\t" + "x".repeat(300));

        filter.doFilter(request, new MockHttpServletResponse(), matching("/api/v1/myDetails"));

        String expected = ("python-requests/2.31.0" + "x".repeat(300)).substring(0, 256);
        verify(clientRouteUse).record(eq("user000001"), eq("GET /api/v1/myDetails"), eq(expected), isNull(),
            any(Instant.class));
    }

    @Test
    void recordsAnEmptyUserAgentWhenTheRequestSendsNone() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/dataTemplates");

        filter.doFilter(request, new MockHttpServletResponse(), matching("/api/v1/dataTemplates"));

        verify(clientRouteUse).record(eq("user000001"), eq("GET /api/v1/dataTemplates"), eq(""), isNull(),
            any(Instant.class));
    }

    @Test
    void recordsNothingForARequestWithoutAnAccount() throws Exception {
        SecurityContextHolder.clearContext();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/myDetails"), new MockHttpServletResponse(), chain);

        assertThat(chain.getRequest()).as("the request went on").isNotNull();
        verifyNoInteractions(lastSeenService, clientRouteUse);
    }

    /** A sign-in (POST /api/v1/authenticate) passes the security chain as Spring's anonymous user. */
    @Test
    void recordsNothingForTheAnonymousUser() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("key", "anonymousUser",
            AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/authenticate"), new MockHttpServletResponse(),
            matching("/api/v1/authenticate"));

        verifyNoInteractions(lastSeenService, clientRouteUse);
    }

    @Test
    void recordsNothingOnTheRoutesTheFilterSkips() throws Exception {
        filter.doFilter(new MockHttpServletRequest("GET", "/management/prometheus"), new MockHttpServletResponse(),
            new MockFilterChain());

        verifyNoInteractions(lastSeenService, clientRouteUse);
    }

    @Test
    void aFailingRecorderLeavesTheRequestAlone() throws Exception {
        doThrow(new IllegalStateException("recorder down")).when(clientRouteUse)
            .record(anyString(), anyString(), anyString(), any(), any());
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/myDetails"), response, chain);

        assertThat(chain.getRequest()).as("the request went on").isNotNull();
        assertThat(response.getStatus()).isEqualTo(200);
        verify(lastSeenService).touch(eq("user000001"), any(Instant.class), isNull(), isNull());
        verify(clientRouteUse).countFilterFailure();
    }

    @Test
    void aFailingLastVisitLeavesTheRouteRecorded() throws Exception {
        doThrow(new IllegalStateException("last seen down")).when(lastSeenService)
            .touch(anyString(), any(), any(), any());

        filter.doFilter(new MockHttpServletRequest("GET", "/api/v1/myDetails"), new MockHttpServletResponse(),
            matching("/api/v1/myDetails"));

        verify(clientRouteUse).record(eq("user000001"), eq("GET /api/v1/myDetails"), eq(""), isNull(),
            any(Instant.class));
        verify(clientRouteUse).countFilterFailure();
    }

    /** The route is still recorded, and the request's own failure goes on unchanged. */
    @Test
    void aFailingRequestIsRecordedAndItsFailurePropagates() {
        ServletException failure = new ServletException("handler failed");

        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest("PUT", "/api/v1/teams/aBcDeFgHiJ1"),
            new MockHttpServletResponse(), (req, res) -> {
                req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/v1/teams/{uid}");
                throw failure;
            })).isSameAs(failure);

        verify(clientRouteUse).record(eq("user000001"), eq("PUT /api/v1/teams/{uid}"), eq(""), isNull(),
            any(Instant.class));
    }

    /**
     * The app version a phone reports is in the request's log context while the request runs, so a log line of the
     * request can name it (the refusal of an upload item does), signed in or not; a malformed or missing one is not
     * put, and nothing stays after the request.
     */
    @Test
    void theReportedAppVersionIsInTheLogContextWhileTheRequestRuns() throws Exception {
        List<String> seen = new ArrayList<>();
        FilterChain readsTheLogContext = (request, response) ->
            seen.add(MDC.get(RequestIdFilter.MDC_APP_VERSION_KEY));

        for (String header : new String[]{"6.1.2+57", "6.1.2 login=777000111", null}) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/dataSubmission/bulk");
            if (header != null) {
                request.addHeader(LastSeenFilter.APP_VERSION_HEADER, header);
            }
            filter.doFilter(request, new MockHttpServletResponse(), readsTheLogContext);
            assertThat(MDC.get(RequestIdFilter.MDC_APP_VERSION_KEY)).as("after the request").isNull();
        }
        SecurityContextHolder.clearContext();
        MockHttpServletRequest anonymous = new MockHttpServletRequest("POST", "/api/v1/authenticate");
        anonymous.addHeader(LastSeenFilter.APP_VERSION_HEADER, "6.1.2+57");
        filter.doFilter(anonymous, new MockHttpServletResponse(), readsTheLogContext);

        assertThat(seen).containsExactly("6.1.2+57", null, null, "6.1.2+57");
    }
}
