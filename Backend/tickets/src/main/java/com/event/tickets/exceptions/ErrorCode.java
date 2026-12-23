package com.event.tickets.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Every error the API answers with: its code, its HTTP status and the one message users see.
 * A null message means the text comes from the rule that refused the request.
 */
public enum ErrorCode {

    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Please sign in."),
    ACCOUNT_NOT_SET_UP(HttpStatus.UNAUTHORIZED, "Your account isn't set up here yet. Contact support."),
    NOT_ALLOWED(HttpStatus.FORBIDDEN, "You don't have access to this."),
    ROLE_PENDING(HttpStatus.FORBIDDEN, "Your request is waiting for approval."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "We couldn't find that."),
    INVITE_CODE_NOT_FOUND(HttpStatus.NOT_FOUND, "This invite code isn't valid."),
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Some details need fixing."),
    SOLD_OUT(HttpStatus.CONFLICT, "These tickets are sold out."),
    LIMIT_REACHED(HttpStatus.CONFLICT, null),
    TICKET_ALREADY_USED(HttpStatus.CONFLICT, "This ticket has already been used."),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many tries. Wait a moment and try again."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong. Try again."),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "We're having trouble right now. Try again in a few minutes."),

    // the wording of these still comes from the rule that raised them; Phases 4 to 7 replace the rules
    INVALID_ARGUMENT(HttpStatus.BAD_REQUEST, null),
    INVALID_INPUT(HttpStatus.BAD_REQUEST, null),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, null),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Send the request as JSON."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, null),
    EVENT_UPDATE_ERROR(HttpStatus.BAD_REQUEST, null),
    INVALID_INVITE_CODE(HttpStatus.BAD_REQUEST, null),
    BUSINESS_RULE_VIOLATION(HttpStatus.CONFLICT, null),
    INVALID_APPROVAL_STATE(HttpStatus.CONFLICT, null),
    TICKET_TYPE_DELETE_NOT_ALLOWED(HttpStatus.CONFLICT, null),
    DISCOUNT_ALREADY_EXISTS(HttpStatus.CONFLICT, null),
    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "An account with this email address already exists."),
    REGISTRATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY, "We couldn't create your account. Try again later."),
    KEYCLOAK_USER_CREATION_FAILED(HttpStatus.CONFLICT,
            "Failed to create your account. This may indicate the email is already registered in the authentication system."),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT,
            "This resource was modified by another request at the same time. Please retry your request."),
    DATA_CONFLICT(HttpStatus.CONFLICT,
            "The request conflicts with existing data. A resource with the same unique identifier may already exist.");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }
}
