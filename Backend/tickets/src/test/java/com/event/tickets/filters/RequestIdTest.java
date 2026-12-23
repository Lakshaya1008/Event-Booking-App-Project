package com.event.tickets.filters;

import static org.assertj.core.api.Assertions.assertThat;

import com.event.tickets.util.RequestIds;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@DisplayName("Every request has one id")
class RequestIdTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    /** Returns the id the logs would show while the request is handled, and the id in the answer. */
    private String[] handle(String sent) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/tickets");
        if (sent != null) {
            request.addHeader(RequestIds.HEADER, sent);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> logged = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> logged.set(MDC.get(RequestIds.LOG_KEY)));
        return new String[] {logged.get(), response.getHeader(RequestIds.HEADER)};
    }

    @Test
    @DisplayName("a new id is logged and returned, and forgotten afterwards")
    void newId() throws Exception {
        String[] first = handle(null);
        assertThat(first[0]).isNotBlank().isEqualTo(first[1]);
        assertThat(handle(null)[0]).isNotEqualTo(first[0]);
        assertThat(MDC.get(RequestIds.LOG_KEY)).isNull();
    }

    @Test
    @DisplayName("a plain id sent by the caller is kept")
    void callersId() throws Exception {
        assertThat(handle("abc12345-from-client")).containsOnly("abc12345-from-client");
    }

    @ParameterizedTest
    @ValueSource(strings = {"short", "two words here", "line\nbreak-in-the-log", "<script>alert(1)</script>"})
    @DisplayName("anything else from the caller is replaced")
    void oddId(String sent) throws Exception {
        assertThat(handle(sent)[0]).isNotEqualTo(sent).matches("[0-9a-f-]{36}");
    }

    @Test
    @DisplayName("work on another thread logs under the same id")
    void otherThread() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();
        MDC.put(RequestIds.LOG_KEY, "request-one");
        Runnable work = RequestIds.carry(() -> seen.set(MDC.get(RequestIds.LOG_KEY)));
        MDC.remove(RequestIds.LOG_KEY);
        Thread thread = new Thread(work);
        thread.start();
        thread.join();
        assertThat(seen.get()).isEqualTo("request-one");
    }
}
