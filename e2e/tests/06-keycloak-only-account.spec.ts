import { expect, test } from "@playwright/test";
import { get, post, STRONG_PASSWORD, uniqueEmail } from "../support/api";
import { scalar } from "../support/db";
import { createKeycloakOnlyUser, tokenFor } from "../support/keycloak";

test.describe.configure({ mode: "serial" });

test("an account that exists only in Keycloak: registration says 409, its token is 401, claim-account links it", async ({ request }) => {
  const email = uniqueEmail("console");
  const id = await createKeycloakOnlyUser(request, email, STRONG_PASSWORD);
  expect(scalar(`select count(*) from users where id = '${id}'`)).toBe("0");

  // /register must not adopt somebody else's account just because the email matches
  const register = await post(request, "/api/v1/auth/register", undefined, {
    email, password: `${STRONG_PASSWORD}-other`, name: "Someone Else",
  });
  expect(register.status()).toBe(409);
  expect(scalar(`select count(*) from users where id = '${id}'`)).toBe("0");

  // the real owner logs in; the application does not know them yet
  const token = await tokenFor(request, email, STRONG_PASSWORD);
  expect((await get(request, "/api/v1/tickets", token)).status()).toBe(401);
  // anonymous callers cannot claim anything
  expect((await post(request, "/api/v1/auth/claim-account", undefined)).status()).toBe(401);

  // the owner claims the account with their own token
  const claim = await post(request, "/api/v1/auth/claim-account", token);
  expect(claim.status()).toBe(200);
  expect(scalar(`select approval_status from users where id = '${id}'`)).toBe("APPROVED");
  expect(scalar(`select email from users where id = '${id}'`)).toBe(email);
  expect((await get(request, "/api/v1/tickets", token)).status()).toBe(200);

  // and claiming again changes nothing
  expect((await post(request, "/api/v1/auth/claim-account", token)).status()).toBe(200);
  expect(scalar(`select count(*) from users where id = '${id}'`)).toBe("1");
});

test("a Keycloak-only account that already holds ORGANIZER is linked as PENDING, not approved", async ({ request }) => {
  const email = uniqueEmail("console.org");
  const id = await createKeycloakOnlyUser(request, email, STRONG_PASSWORD, "ORGANIZER");
  const token = await tokenFor(request, email, STRONG_PASSWORD);

  expect((await post(request, "/api/v1/auth/claim-account", token)).status()).toBe(200);
  expect(scalar(`select approval_status from users where id = '${id}'`)).toBe("PENDING");
  expect((await get(request, "/api/v1/events", token)).status()).toBe(403);
});
