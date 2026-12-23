import { expect, test } from "@playwright/test";
import { API } from "../support/env";
import { demoToken } from "../support/keycloak";
import { get } from "../support/api";

// Last file on purpose: it uses up this machine's anonymous allowance (60 requests a minute per address).
test("public events list: a caller cannot escape the limit by changing X-Forwarded-For", async ({ request }) => {
  const statuses: number[] = [];
  for (let i = 0; i < 90; i++) {
    const res = await request.get(`${API}/api/v1/published-events`, {
      headers: { "X-Forwarded-For": `198.51.100.${i + 1}` }, // a different "client" every time
    });
    statuses.push(res.status());
  }
  const ok = statuses.filter((s) => s === 200).length;
  const limited = statuses.filter((s) => s === 429).length;

  expect(limited).toBeGreaterThan(0);
  expect(ok).toBeLessThanOrEqual(60);
  expect(ok + limited).toBe(90);

  const again = await request.get(`${API}/api/v1/published-events`, { headers: { "X-Forwarded-For": "203.0.113.250" } });
  expect(again.status()).toBe(429);
  expect((await again.json()).code).toBe("RATE_LIMITED");
  expect(Number(again.headers()["retry-after"])).toBeGreaterThan(0);
});

test("the limit is per caller: a logged-in user is not affected by the exhausted anonymous allowance", async ({ request }) => {
  const token = await demoToken(request, "attendee");
  expect((await get(request, "/api/v1/tickets", token)).status()).toBe(200);
});
