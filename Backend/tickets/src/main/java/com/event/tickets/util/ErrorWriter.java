package com.event.tickets.util;

import com.event.tickets.domain.dtos.ErrorDto;
import com.event.tickets.exceptions.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

/** Answers with an error from places that run before the controllers, such as filters. */
public final class ErrorWriter {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ErrorWriter() {
    }

    public static void write(HttpServletResponse response, ErrorCode code) throws IOException {
        write(response, ErrorDto.of(code));
    }

    /** 429 with the wait in both the Retry-After header and the body. */
    public static void writeRateLimited(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
        write(response, ErrorDto.rateLimited(retryAfterSeconds));
    }

    private static void write(HttpServletResponse response, ErrorDto error) throws IOException {
        response.setStatus(error.status());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write(JSON.writeValueAsString(error));
    }
}
