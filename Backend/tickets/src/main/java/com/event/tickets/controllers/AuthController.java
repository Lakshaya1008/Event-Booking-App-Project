package com.event.tickets.controllers;

import com.event.tickets.domain.dtos.RegisterRequestDto;
import com.event.tickets.domain.dtos.RegisterResponseDto;
import com.event.tickets.services.RegistrationService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/**
 * Authentication Controller
 *
 * Handles public authentication endpoints including user registration.
 * All endpoints are public (no authentication required).
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Slf4j
public class AuthController {

  private final RegistrationService registrationService;

  /**
   * Registers a new user via invite code or as ATTENDEE (no invite).
   *
   * This endpoint is PUBLIC and does not require authentication.
   * It creates a Keycloak user and local database record with PENDING approval status.
   *
   * Registration Flow:
   * - If inviteCode provided: Validate invite and assign role from invite
   * - If no inviteCode: Assign ATTENDEE role
   * - Always creates user with approval_status = PENDING
   * - No JWT token issued (user must wait for approval)
   *
   * @param request Registration request with optional invite code
   * @return Registration response with confirmation details
   */
  @PostMapping("/register")
  public ResponseEntity<RegisterResponseDto> register(@Valid @RequestBody RegisterRequestDto request) {
    log.info("Registration attempt: email={}, inviteCode={}",
        request.getEmail(),
        request.getInviteCode() != null ? "PROVIDED" : "NONE");

    try {
      RegisterResponseDto response = registrationService.register(request);

      log.info("Registration successful: email={}, role={}, requiresApproval={}",
          response.getEmail(),
          response.getAssignedRole(),
          response.isRequiresApproval());

      return ResponseEntity.status(HttpStatus.CREATED).body(response);

    } catch (Exception e) {
      log.error("Registration failed: email={}, error={}", request.getEmail(), e.getMessage());
      throw e; // Let GlobalExceptionHandler handle the response
    }
  }

  /**
   * Links the caller's own identity-provider account to a local user record. Needs a valid token,
   * which is the proof that the caller owns the account (see {@link RegistrationService#claimExistingAccount}).
   * The approval gate does not apply: this is how an account without a local record gets one.
   */
  @PostMapping("/claim-account")
  public ResponseEntity<RegisterResponseDto> claimAccount(
      @AuthenticationPrincipal Jwt jwt, Authentication authentication) {
    if (jwt == null || jwt.getSubject() == null) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    UUID userId;
    try {
      userId = UUID.fromString(jwt.getSubject());
    } catch (IllegalArgumentException e) {
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    String name = jwt.getClaimAsString("name");
    if (name == null) {
      name = jwt.getClaimAsString("preferred_username");
    }
    // The roles the token already grants (SecurityConfig turns them into ROLE_* authorities).
    List<String> roles = authentication.getAuthorities().stream()
        .map(GrantedAuthority::getAuthority)
        .filter(a -> a.startsWith("ROLE_"))
        .map(a -> a.substring("ROLE_".length()))
        .toList();
    return ResponseEntity.ok(
        registrationService.claimExistingAccount(userId, jwt.getClaimAsString("email"), name, roles));
  }
}
