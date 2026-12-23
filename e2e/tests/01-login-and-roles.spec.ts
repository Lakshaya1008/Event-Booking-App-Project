import { expect, test } from "@playwright/test";
import { get, post } from "../support/api";
import { DEMO, DEMO_PASSWORD, DemoRole } from "../support/env";
import { claims, demoToken, tokenFor } from "../support/keycloak";

// Real Keycloak, real backend. Every demo account logs in, its token carries its role, and the backend lets it
// through exactly where that role belongs (status codes, not just "no error").
const matrix: Record<DemoRole, { allowed: string[]; refused: string[] }> = {
  admin: {
    allowed: ["/api/v1/admin/approvals/pending", "/api/v1/audit"],
    refused: ["/api/v1/tickets", "/api/v1/events"],
  },
  organizer: {
    allowed: ["/api/v1/events", "/api/v1/tickets"],
    refused: ["/api/v1/admin/approvals/pending", "/api/v1/audit"],
  },
  staff: {
    allowed: [`/api/v1/ticket-validations/events/${DEMO.event}`],
    refused: ["/api/v1/events", "/api/v1/tickets", "/api/v1/admin/approvals/pending"],
  },
  attendee: {
    allowed: ["/api/v1/tickets"],
    refused: ["/api/v1/events", "/api/v1/admin/approvals/pending", `/api/v1/ticket-validations/events/${DEMO.event}`],
  },
};

for (const role of Object.keys(matrix) as DemoRole[]) {
  test(`${role}: logs in through Keycloak, token carries ${role.toUpperCase()}, API allows and refuses by role`, async ({ request }) => {
    const token = await demoToken(request, role);
    const c = claims(token);
    expect(c.sub).toBe(DEMO.users[role].id);
    expect(c.realm_access.roles).toContain(role.toUpperCase());
    expect(c.iss).toBe("http://localhost:9090/realms/event-ticket-platform");

    for (const path of matrix[role].allowed) {
      expect(await (await get(request, path, token)).status(), `${role} GET ${path}`).toBe(200);
    }
    for (const path of matrix[role].refused) {
      expect(await (await get(request, path, token)).status(), `${role} GET ${path}`).toBe(403);
    }
  });
}

test("a wrong password is refused by Keycloak and no token is issued", async ({ request }) => {
  await expect(tokenFor(request, DEMO.users.attendee.email, DEMO_PASSWORD() + "x")).rejects.toThrow(/login failed/);
});

test("protected endpoints answer 401 without a token and with a garbage token", async ({ request }) => {
  expect((await get(request, "/api/v1/tickets")).status()).toBe(401);
  expect((await get(request, "/api/v1/tickets", "not-a-jwt")).status()).toBe(401);
  expect((await post(request, "/api/v1/ticket-validations", undefined, {})).status()).toBe(401);
});

test("the published events list is public and shows the seeded event with its ticket types", async ({ request }) => {
  const res = await get(request, "/api/v1/published-events");
  expect(res.status()).toBe(200);
  const body = await res.json();
  expect(body.content.map((e: any) => e.name)).toContain(DEMO.eventName);
  const detail = await get(request, `/api/v1/published-events/${DEMO.event}`);
  expect(detail.status()).toBe(200);
  const names = (await detail.json()).ticketTypes.map((t: any) => t.name);
  expect(names).toEqual(expect.arrayContaining(["General admission", "Front row"]));
});
