package com.event.tickets.services;

import com.event.tickets.domain.dtos.RegisterRequestDto;
import com.event.tickets.domain.dtos.RegisterResponseDto;
import java.util.Collection;
import java.util.UUID;

/**
 * Registration Service - PRODUCTION HARDENED
 *
 * Handles invite-based user registration with transaction safety.
 *
 * ATOMIC TRANSACTION GUARANTEE:
 * - Either ALL steps succeed OR ALL steps rollback
 * - No partial registration states
 * - No orphaned Keycloak users
 * - No double-redemption of invite codes
 *
 * FAILURE SAFETY:
 * - Keycloak creation fails → invite NOT marked used
 * - Role assignment fails → Keycloak user deleted, invite NOT marked used
 * - DB persistence fails → Keycloak user deleted, invite NOT marked used
 * - Staff assignment fails → Full rollback
 *
 * RETRY SAFETY:
 * - Duplicate submissions detected via email uniqueness
 * - Optimistic locking prevents concurrent invite redemption
 * - Idempotent where possible
 */
public interface RegistrationService {

  /**
   * Registers a new user via invite code.
   *
   * TRANSACTION FLOW:
   * 1. Validate invite code (exists, PENDING status, not expired)
   * 2. Check email not already registered
   * 3. Create user in Keycloak
   * 4. Assign role from invite code in Keycloak
   * 5. Create user record in database (status=PENDING)
   * 6. If STAFF role: Assign to event
   * 7. Mark invite code as REDEEMED
   *
   * ROLLBACK ON ANY FAILURE:
   * - Delete Keycloak user if created
   * - Do NOT mark invite as used
   * - Log failure for investigation
   *
   * @param request Registration request with invite code, email, password, name
   * @return Registration response with success details
   * @throws com.event.tickets.exceptions.InvalidInviteCodeException if invite invalid
   * @throws com.event.tickets.exceptions.EmailAlreadyInUseException if email taken
   * @throws com.event.tickets.exceptions.RegistrationException on other failures
   */
  RegisterResponseDto register(RegisterRequestDto request);

  /**
   * Creates the local record for an account that already exists in the identity provider but has
   * no row here (created in the Keycloak console, imported, or left over from a failed
   * registration). The caller proves ownership by holding a valid token for that account, so
   * this is safe where adopting an account on /register (which only knows an email) is not.
   *
   * The new user is APPROVED only if the account holds no role above ATTENDEE; otherwise it is
   * PENDING and an admin has to approve it. Calling it again for an existing user changes nothing.
   *
   * @param roles the roles from the caller's own token (the same ones that authorize its requests).
   *              They are not read from the identity provider, which would need the local record
   *              that this method is about to create.
   * @throws com.event.tickets.exceptions.EmailAlreadyInUseException if another local user has this email
   * @throws com.event.tickets.exceptions.RegistrationException if the token carries no email
   */
  RegisterResponseDto claimExistingAccount(UUID userId, String email, String name, Collection<String> roles);
}
