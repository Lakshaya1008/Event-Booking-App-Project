import { expect, test } from "@playwright/test";
import { get, post } from "../support/api";
import { scalar } from "../support/db";
import { DEMO } from "../support/env";
import { demoToken } from "../support/keycloak";

test.describe.configure({ mode: "serial" });

async function staffInvite(request: any): Promise<string> {
  const organizer = await demoToken(request, "organizer");
  const res = await post(request, "/api/v1/invites", organizer, {
    roleName: "STAFF", eventId: DEMO.event, expirationHours: 24,
  });
  expect(res.status()).toBe(201);
  return (await res.json()).code;
}

test("approved STAFF redeeming another STAFF invite is NOT locked out", async ({ request }) => {
  const staff = await demoToken(request, "staff");
  const code = await staffInvite(request);

  const redeemed = await post(request, "/api/v1/invites/redeem", staff, { code });
  expect(redeemed.status()).toBe(200);

  expect(scalar(`select approval_status from users where id = '${DEMO.users.staff.id}'`)).toBe("APPROVED");
  // still able to do their job right after redeeming
  expect((await get(request, `/api/v1/ticket-validations/events/${DEMO.event}`, staff)).status()).toBe(200);
});

test("approved ORGANIZER redeeming a STAFF invite is NOT locked out", async ({ request }) => {
  const organizer = await demoToken(request, "organizer");
  const code = await staffInvite(request);

  const redeemed = await post(request, "/api/v1/invites/redeem", organizer, { code });
  expect(redeemed.status()).toBe(200);

  expect(scalar(`select approval_status from users where id = '${DEMO.users.organizer.id}'`)).toBe("APPROVED");
  expect((await get(request, "/api/v1/events", organizer)).status()).toBe(200);
});

test("an invite code can be redeemed only once", async ({ request }) => {
  const code = await staffInvite(request);
  const staff = await demoToken(request, "staff");
  expect((await post(request, "/api/v1/invites/redeem", staff, { code })).status()).toBe(200);
  const again = await post(request, "/api/v1/invites/redeem", staff, { code });
  expect(again.status()).toBeGreaterThanOrEqual(400);
  expect(again.status()).toBeLessThan(500);
  expect(scalar(`select status from invite_codes where code = '${code}'`)).toBe("REDEEMED");
});
