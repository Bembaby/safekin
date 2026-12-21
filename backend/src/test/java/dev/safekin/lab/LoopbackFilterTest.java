package dev.safekin.lab;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LoopbackFilterTest {
    private void request(String host, String origin, String site, int length, int expected) throws Exception {
        var request = new MockHttpServletRequest("POST", "/lab/v1/grants");
        request.addHeader("Host", host);
        request.addHeader("Origin", origin);
        request.addHeader("Sec-Fetch-Site", site);
        if (length >= 0) request.setContent(new byte[length]);
        var chain = new MockFilterChain();
        var response = new MockHttpServletResponse();
        new LoopbackFilter().doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(expected);
        if (expected == 200) assertThat(chain.getRequest()).isSameAs(request);
        else {
            assertThat(chain.getRequest()).isNull();
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
            assertThat(response.getContentAsString()).doesNotContain(host, origin);
        }
    }

    @Test
    void rejectsCrossOriginRequestsAndOversizedBodiesBeforeBinding() throws Exception {
        String host = "127.0.0.1:4173";
        String origin = "http://" + host;
        request(host, origin, "same-origin", 16384, 200);
        request(host, origin, "same-origin", 16385, 413);
        request(host, origin, "same-origin", -1, 413);
        request(host, origin, "cross-site", 20, 403);
        request(host, "https://outside.example", "same-origin", 20, 403);
        request("outside.example", origin, "same-origin", 20, 403);
    }
}
