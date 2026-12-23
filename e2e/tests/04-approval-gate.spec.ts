import { expect, test } from "@playwright/test";
import { get, post, STRONG_PASSWORD, uniqueEmail } from "../support/api";
import { scalar } from "../support/db";
import { demoToken, tokenFor } from "../support/keycloak";

test.describe.configure({ mode: "serial" });

test("an approved user who redeems an ORGANIZER invite is held for approval; the gate also covers look-alike paths", async ({ request }) => {
  // 1. real registration (public endpoint) -> attendee, approved at once, can log in
  const email = uniqueEmail("gate");
  const registered = await post(request, "/api/v1/auth/register", undefined, {
    email, password: STRONG_PASSWORD, name: "Gate Tester",
  });
  expect(registered.status()).toBe(201);
  const token = await tokenFor(request, email, STRONG_PASSWORD);
  expect((await get(request, "/api/v1/tickets", token)).status()).toBe(200);
  const userId = scalar(`select id from users where email = '${email}'`);
  expect(scalar(`select approval_status from users where id = '${userId}'`)).toBe("APPROVED");

  // 2. the admin creates an ORGANIZER invite, the user redeems it
  const admin = await demoToken(request, "admin");
  const invite = await post(request, "/api/v1/invites", admin, { roleName: "ORGANIZER", expirationHours: 24 });
  expect(invite.status()).toBe(201);
  const code: string = (await invite.json()).code;
  const redeemed = await post(request, "/api/v1/invites/redeem", token, { code });
  expect(redeemed.status()).toBe(200);

  // 3. the database says PENDING, and the gate refuses normal endpoints with 403
  expect(scalar(`select approval_status from users where id = '${userId}'`)).toBe("PENDING");
  expect((await get(request, "/api/v1/tickets", token)).status()).toBe(403);

  // 4. look-alike paths that merely START like an ungated path are still gated: 403 from the gate,
  //    not 404 from an unmapped route that the gate let through
  expect((await get(request, "/api/v1/authors", token)).status()).toBe(403);
  expect((await get(request, "/api/v1/published-events-admin", token)).status()).toBe(403);
  expect((await get(request, "/actuatorfoo", token)).status()).toBe(403);
  // while the real ungated path still works for the pending user
  expect((await get(request, "/api/v1/published-events", token)).status()).toBe(200);

  // 5. an admin approves and the same token works again
  const approved = await post(request, `/api/v1/admin/approvals/${userId}/approve`, admin);
  expect(approved.status()).toBe(200);
  expect(scalar(`select approval_status from users where id = '${userId}'`)).toBe("APPROVED");
  expect((await get(request, "/api/v1/tickets", token)).status()).toBe(200);
});
