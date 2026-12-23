package com.event.tickets.controllers;

import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import com.event.tickets.exceptions.TicketAlreadyUsedException;
import com.event.tickets.exceptions.TicketLimitReachedException;
import com.event.tickets.exceptions.ErrorCode;
import com.event.tickets.domain.dtos.ErrorDto;
import com.event.tickets.exceptions.EventNotFoundException;
import com.event.tickets.exceptions.EventUpdateException;
import com.event.tickets.exceptions.InvalidInviteCodeException;
import com.event.tickets.exceptions.InviteCodeNotFoundException;
import com.event.tickets.exceptions.KeycloakOperationException;
import com.event.tickets.exceptions.KeycloakUserCreationException;
import com.event.tickets.exceptions.QrCodeGenerationException;
import com.event.tickets.exceptions.QrCodeNotFoundException;
import com.event.tickets.exceptions.RegistrationException;
import com.event.tickets.exceptions.TicketNotFoundException;
import com.event.tickets.exceptions.TicketTypeNotFoundException;
import com.event.tickets.exceptions.TicketsSoldOutException;
import com.event.tickets.exceptions.UserNotFoundException;
import com.event.tickets.exceptions.EmailAlreadyInUseException;
import com.event.tickets.exceptions.InvalidBusinessStateException;
import com.event.tickets.exceptions.InvalidInputException;
import com.event.tickets.exceptions.SystemUserNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DatabindException;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @Value("${spring.profiles.active:prod}")
    private String activeProfile;

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorDto> handleValidationException(
            MethodArgumentNotValidException ex, HttpServletRequest request) {
        log.warn("Validation error on {}: {}", request.getRequestURI(), ex.getBindingResult().getErrorCount());
        return invalid(ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new ErrorDto.FieldProblem(e.getField(), e.getDefaultMessage()))
                .toList());
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorDto> handleConstraintViolationException(
            ConstraintViolationException ex, HttpServletRequest request) {
        return invalid(ex.getConstraintViolations().stream()
                .map(v -> new ErrorDto.FieldProblem(v.getPropertyPath().toString(), v.getMessage()))
                .toList());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorDto> handleInvalidArgument(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.INVALID_ARGUMENT, ex.getMessage());
    }

    @ExceptionHandler(InvalidInputException.class)
    public ResponseEntity<ErrorDto> handleInvalidInput(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.INVALID_INPUT, ex.getMessage());
    }

    /** A value in the URL has the wrong format, such as an id that is not a UUID. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorDto> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        String message = ex.getParameter().hasParameterAnnotation(PathVariable.class)
                ? "This link isn't valid."
                : "The value for '" + ex.getName() + "' isn't valid.";
        return answer(ErrorCode.INVALID_REQUEST, message);
    }

    /** The body is missing, is not JSON, or a field has the wrong format, such as a date or an id. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorDto> handleUnreadableBody(
            HttpMessageNotReadableException ex, HttpServletRequest request) {
        String field = ex.getCause() instanceof DatabindException cause
                ? cause.getPath().stream().map(JacksonException.Reference::getPropertyName)
                        .filter(Objects::nonNull).collect(Collectors.joining("."))
                : "";
        String message = field.isEmpty()
                ? "The request couldn't be read. Check it and try again."
                : "The value for '" + field + "' isn't valid.";
        return answer(ErrorCode.INVALID_REQUEST, message);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorDto> handleUnsupportedMediaType(
            HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        return answer(ErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    @ExceptionHandler(TicketsSoldOutException.class)
    public ResponseEntity<ErrorDto> handleSoldOut(Exception ex, HttpServletRequest request) {
        log.info("Tickets sold out: {}", request.getRequestURI());
        return answer(ErrorCode.SOLD_OUT, ex.getMessage());
    }

    @ExceptionHandler(TicketLimitReachedException.class)
    public ResponseEntity<ErrorDto> handleLimitReached(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.LIMIT_REACHED, ex.getMessage());
    }

    @ExceptionHandler(TicketAlreadyUsedException.class)
    public ResponseEntity<ErrorDto> handleTicketAlreadyUsed(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.TICKET_ALREADY_USED);
    }

    @ExceptionHandler({EventNotFoundException.class, TicketNotFoundException.class, TicketTypeNotFoundException.class,
            UserNotFoundException.class, QrCodeNotFoundException.class, com.event.tickets.exceptions.DiscountNotFoundException.class,
            NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<ErrorDto> handleNotFound(Exception ex, HttpServletRequest request) {
        log.warn("Not found: {} {}", request.getMethod(), request.getRequestURI());
        return answer(ErrorCode.NOT_FOUND);
    }

    @ExceptionHandler(EventUpdateException.class)
    public ResponseEntity<ErrorDto> handleEventUpdateError(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.EVENT_UPDATE_ERROR, ex.getMessage());
    }

    @ExceptionHandler(InviteCodeNotFoundException.class)
    public ResponseEntity<ErrorDto> handleInviteCodeNotFound(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.INVITE_CODE_NOT_FOUND);
    }

    @ExceptionHandler(InvalidInviteCodeException.class)
    public ResponseEntity<ErrorDto> handleInvalidInviteCode(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.INVALID_INVITE_CODE, ex.getMessage());
    }

    @ExceptionHandler(EmailAlreadyInUseException.class)
    public ResponseEntity<ErrorDto> handleEmailAlreadyRegistered(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.EMAIL_ALREADY_REGISTERED);
    }

    @ExceptionHandler(RegistrationException.class)
    public ResponseEntity<ErrorDto> handleRegistrationFailed(Exception ex, HttpServletRequest request) {
        log.error("Registration failed: {}", ex.getMessage());
        return answer(ErrorCode.REGISTRATION_FAILED, sanitizeErrorMessage(ex.getMessage()));
    }

    @ExceptionHandler(KeycloakUserCreationException.class)
    public ResponseEntity<ErrorDto> handleKeycloakUserCreationFailed(Exception ex, HttpServletRequest request) {
        log.error("Keycloak user creation failed: {}", ex.getMessage());
        return answer(ErrorCode.KEYCLOAK_USER_CREATION_FAILED);
    }

    @ExceptionHandler({AuthenticationException.class, BadCredentialsException.class})
    public ResponseEntity<ErrorDto> handleUnauthenticated(Exception ex, HttpServletRequest request) {
        log.warn("Authentication failed: {}", request.getRequestURI());
        return answer(ErrorCode.UNAUTHENTICATED);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorDto> handleNotAllowed(Exception ex, HttpServletRequest request) {
        log.warn("Access denied: {} {}", request.getMethod(), request.getRequestURI());
        return answer(ErrorCode.NOT_ALLOWED);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorDto> handleMethodNotAllowed(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.METHOD_NOT_ALLOWED, "HTTP method " + request.getMethod() + " is not supported for this endpoint.");
    }

    @ExceptionHandler(InvalidBusinessStateException.class)
    public ResponseEntity<ErrorDto> handleBusinessRuleViolation(Exception ex, HttpServletRequest request) {
        log.warn("Business state conflict: {}", ex.getMessage());
        return answer(ErrorCode.BUSINESS_RULE_VIOLATION, ex.getMessage());
    }

    @ExceptionHandler(com.event.tickets.exceptions.InvalidApprovalStateException.class)
    public ResponseEntity<ErrorDto> handleInvalidApprovalState(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.INVALID_APPROVAL_STATE, ex.getMessage());
    }

    @ExceptionHandler(com.event.tickets.exceptions.TicketTypeDeleteNotAllowedException.class)
    public ResponseEntity<ErrorDto> handleTicketTypeDeleteNotAllowed(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.TICKET_TYPE_DELETE_NOT_ALLOWED, ex.getMessage());
    }

    @ExceptionHandler(com.event.tickets.exceptions.DiscountAlreadyExistsException.class)
    public ResponseEntity<ErrorDto> handleDiscountAlreadyExists(Exception ex, HttpServletRequest request) {
        return answer(ErrorCode.DISCOUNT_ALREADY_EXISTS, ex.getMessage());
    }

    @ExceptionHandler(org.springframework.orm.ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ErrorDto> handleConcurrentModification(Exception ex, HttpServletRequest request) {
        log.warn("Optimistic locking conflict at {}: {}", request.getRequestURI(), ex.getMessage());
        return answer(ErrorCode.CONCURRENT_MODIFICATION);
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<ErrorDto> handleDataConflict(Exception ex, HttpServletRequest request) {
        log.warn("Data integrity violation: {}", request.getRequestURI());
        return answer(ErrorCode.DATA_CONFLICT);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorDto> handleInternalError(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception at {}: {}", request.getRequestURI(), ex.getMessage(), ex);
        return answer(ErrorCode.INTERNAL_ERROR);
    }

    private static ResponseEntity<ErrorDto> invalid(List<ErrorDto.FieldProblem> fields) {
        return send(ErrorDto.of(ErrorCode.VALIDATION_FAILED, null, fields));
    }

    private static ResponseEntity<ErrorDto> answer(ErrorCode code) {
        return send(ErrorDto.of(code));
    }

    private static ResponseEntity<ErrorDto> answer(ErrorCode code, String message) {
        return send(ErrorDto.of(code, message, null));
    }

    private static ResponseEntity<ErrorDto> send(ErrorDto error) {
        return ResponseEntity.status(error.status()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(error);
    }

    private String sanitizeErrorMessage(String message) {
        if (message == null) return "An error occurred";
        if ("dev".equals(activeProfile) || "local".equals(activeProfile)) return message;

        String sanitized = message;
        sanitized = sanitized.replaceAll("(?i)user with id '[a-f0-9-]{36}'", "user");
        sanitized = sanitized.replaceAll("(?i)event with id '[a-f0-9-]{36}'", "event");
        sanitized = sanitized.replaceAll("(?i)at [a-z0-9._]+\\([^)]+\\)", "");
        sanitized = sanitized.replaceAll("(?i)SQL.*?;", "database query");
        if (sanitized.length() > 300) sanitized = sanitized.substring(0, 300) + "...";
        return sanitized;
    }
}