package com.event.tickets.domain.dtos;

import com.event.tickets.exceptions.ErrorCode;
import com.event.tickets.util.RequestIds;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;
import org.slf4j.MDC;

/** The one shape of every API error (served as application/problem+json). */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ErrorDto(int status, String title, String code, String message, String requestId,
                       List<FieldProblem> fieldErrors, Map<String, Long> details) {

    public record FieldProblem(String field, String message) {
    }

    public static ErrorDto of(ErrorCode code, String message, List<FieldProblem> fieldErrors) {
        return new ErrorDto(code.status().value(), code.status().getReasonPhrase(), code.name(),
                text(code, message),
                MDC.get(RequestIds.LOG_KEY), fieldErrors, null);
    }

    /** Never empty: a rule that gave no text still gets an answer the website can show. */
    private static String text(ErrorCode code, String message) {
        if (message != null && !message.isBlank()) {
            return message;
        }
        return code.message() != null ? code.message() : "Something about this request isn't allowed.";
    }

    public static ErrorDto rateLimited(long retryAfterSeconds) {
        ErrorDto error = of(ErrorCode.RATE_LIMITED);
        return new ErrorDto(error.status, error.title, error.code, error.message, error.requestId, null,
                Map.of("retryAfterSeconds", retryAfterSeconds));
    }

    public static ErrorDto of(ErrorCode code) {
        return of(code, null, null);
    }
}
