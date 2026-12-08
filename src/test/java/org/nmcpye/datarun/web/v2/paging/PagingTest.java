package org.nmcpye.datarun.web.v2.paging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.web.v2.problem.ApiProblemException;
import org.nmcpye.datarun.web.v2.problem.ProblemCode;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** Keyset paging: limits, cursors that carry their list and position only, pages without totals, and the next link. */
class PagingTest {

    private static final String LIST = "things";

    @AfterEach
    void noRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void theLimitDefaultsTo50AndIsAWholeNumberFrom1To200() {
        assertThat(PageQuery.of(null, null)).isEqualTo(new PageQuery(50, null));
        assertThat(PageQuery.of("", "")).isEqualTo(new PageQuery(50, null));
        assertThat(PageQuery.of("1", null).limit()).isEqualTo(1);
        assertThat(PageQuery.of("200", null).limit()).isEqualTo(200);
        assertThat(PageQuery.of("10", null).fetchSize()).isEqualTo(11);
        for (String bad : List.of("0", "201", "-1", "abc", "1.5", "99999999999")) {
            ApiProblemException problem = catchThrowableOfType(ApiProblemException.class, () -> PageQuery.of(bad, null));
            assertThat(problem).as("limit=%s", bad).isNotNull();
            assertThat(problem.code()).isEqualTo(ProblemCode.BAD_REQUEST);
            assertThat(problem.errors().get(0).parameter()).isEqualTo("limit");
        }
    }

    @Test
    void aCursorRoundTripsItsKeysWithinItsList() {
        Instant at = Instant.parse("2026-12-03T14:02:11.123456Z");
        String token = CursorCodec.encode(LIST, List.of(42L, "01JDQ3ZK5V8Y7M2N4P6R8T0W2X", at, 7));
        assertThat(token).matches("[A-Za-z0-9_-]+");

        Cursor cursor = PageQuery.of(null, token).after(LIST).orElseThrow();
        assertThat(cursor.size()).isEqualTo(4);
        assertThat(cursor.longAt(0)).isEqualTo(42L);
        assertThat(cursor.stringAt(1)).isEqualTo("01JDQ3ZK5V8Y7M2N4P6R8T0W2X");
        assertThat(cursor.instantAt(2)).isEqualTo(at);
        assertThat(cursor.longAt(3)).isEqualTo(7L);
        assertThat(PageQuery.of(null, null).after(LIST)).isEmpty();
    }

    @Test
    void aCursorOfAnotherListOrNoCursorAtAllIsRefusedWithoutRepeatingIt() {
        String token = CursorCodec.encode(LIST, List.of(42L));
        List<String> refused = List.of(
            "%%%",
            Base64.getUrlEncoder().encodeToString("not json".getBytes(StandardCharsets.UTF_8)),
            b64("{\"v\":2,\"l\":\"things\",\"k\":[1]}"),
            b64("{\"v\":1,\"k\":[1]}"),
            b64("{\"v\":1,\"l\":7,\"k\":[1]}"),
            b64("{\"v\":1,\"l\":\"things\",\"k\":[]}"),
            b64("{\"v\":1,\"l\":\"things\",\"k\":[1.5]}"),
            b64("{\"v\":1,\"l\":\"things\",\"k\":[{\"x\":1}]}"),
            b64("[1,2]"),
            token.substring(0, token.length() - 3));
        for (String bad : refused) {
            assertInvalid(() -> CursorCodec.decode(bad, LIST), bad);
        }
        assertInvalid(() -> CursorCodec.decode(token, "others"), token);
        assertInvalid(() -> PageQuery.of(null, "a".repeat(CursorCodec.MAX_LENGTH + 1)), "a".repeat(20));
        Cursor cursor = CursorCodec.decode(token, LIST);
        assertInvalid(() -> cursor.stringAt(0), token);
        assertInvalid(() -> cursor.longAt(1), token);
        assertInvalid(() -> CursorCodec.decode(CursorCodec.encode(LIST, List.of("x")), LIST).instantAt(0), token);
    }

    /** A cursor carries its format, its list's name and its position, and nothing else: no filter and no caller. */
    @Test
    void aCursorHoldsOnlyItsFormatItsListAndItsPosition() throws Exception {
        Instant created = Instant.parse("2026-12-03T14:02:11.123456Z");
        String token = CursorCodec.encode("submissions", List.of(created, "01JDQ3ZK5V8Y7M2N4P6R8T0W2X"));

        JsonNode decoded = new ObjectMapper().readTree(Base64.getUrlDecoder().decode(token));

        assertThat(decoded.fieldNames()).toIterable().containsExactly("v", "l", "k");
        assertThat(decoded.get("l").asText()).isEqualTo("submissions");
        assertThat(decoded.get("k")).hasSize(2);
        assertThat(CursorCodec.decode(token, "submissions").instantAt(0)).isEqualTo(created);
    }

    @Test
    void aKeysetPageShowsTheLimitAndContinuesAfterTheLastRowShown() {
        PageQuery query = PageQuery.of("2", null);
        List<Long> rows = List.of(10L, 20L, 30L);

        Page<String> page = Keyset.page(rows, query, LIST, row -> List.of(row), row -> "item-" + row);

        assertThat(page.items()).containsExactly("item-10", "item-20");
        assertThat(CursorCodec.decode(page.next(), LIST).longAt(0)).isEqualTo(20L);
        assertThat(Keyset.page(List.of(10L, 20L), query, LIST, row -> List.of(row), row -> row).next())
            .as("exactly the limit: the last page").isNull();
        assertThat(Keyset.page(List.of(), query, LIST, row -> List.of(row), row -> row).items()).isEmpty();
        List<Long> tooMany = LongStream.rangeClosed(1, 4).boxed().toList();
        assertThatThrownBy(() -> Keyset.page(tooMany, query, LIST, row -> List.of(row), row -> row))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aGetPageLinksItsNextPageWithTheSameFiltersAndNoOtherResponseDoes() {
        MockHttpServletRequest get = new MockHttpServletRequest("GET", "/api/v2/things");
        get.setQueryString("group=a&limit=2&cursor=old");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(get));

        ResponseEntity<Page<String>> response = PageResponses.ok(new Page<>(List.of("x"), "next-token"));
        assertThat(response.getHeaders().getFirst(HttpHeaders.LINK))
            .isEqualTo("</api/v2/things?group=a&limit=2&cursor=next-token>; rel=\"next\"");
        assertThat(PageResponses.ok(new Page<>(List.of("x"), null)).getHeaders().containsKey(HttpHeaders.LINK))
            .as("last page").isFalse();

        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/api/v2/things/search");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(post));
        assertThat(PageResponses.ok(new Page<>(List.of("x"), "next-token")).getHeaders().containsKey(HttpHeaders.LINK))
            .as("a search body carries next in the body only").isFalse();
    }

    /** A raw '[', '|', space, non-ASCII character or stray '%' in the query never fails the request's next link. */
    @Test
    void theNextLinkIsAValidUriWhateverTheQueryHolds() {
        MockHttpServletRequest get = new MockHttpServletRequest("GET", "/api/v2/things");
        get.setQueryString("group=a&tags=[x]&sep=|&q=a+b&raw=sp ace&name=%E2%9C%93&odd=50%&arabic=\u0634&cursor=old&limit=2");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(get));

        String link = PageResponses.ok(new Page<>(List.of("x"), "next-token")).getHeaders().getFirst(HttpHeaders.LINK);

        assertThat(link).isEqualTo("</api/v2/things?group=a&tags=%5Bx%5D&sep=%7C&q=a+b&raw=sp%20ace&name=%E2%9C%93"
            + "&odd=50%25&arabic=%D8%B4&limit=2&cursor=next-token>; rel=\"next\"");
        java.net.URI.create(link.substring(1, link.indexOf('>')));
    }

    private static String b64(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertInvalid(Runnable decode, String token) {
        ApiProblemException problem = catchThrowableOfType(ApiProblemException.class, decode::run);
        assertThat(problem).as("refused: %s", token).isNotNull();
        assertThat(problem.code()).isEqualTo(ProblemCode.INVALID_CURSOR);
        assertThat(problem.detail()).doesNotContain(token);
    }
}
