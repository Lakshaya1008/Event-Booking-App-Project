import { APIRequestContext, request as newContext } from "@playwright/test";
import { createHash, randomBytes } from "node:crypto";
import { CLIENT_ID, DEMO, DEMO_PASSWORD, DemoRole, KEYCLOAK, KEYCLOAK_ADMIN_PASSWORD, REALM } from "./env";

/**
 * Logs in the way the website does: Keycloak's own login page, then a code exchanged with PKCE (direct password
 * login is off for this realm). Each call has its own cookies, so it never reuses another user's session.
 */
export async function tokenFor(_request: APIRequestContext, email: string, password: string): Promise<string> {
  const session = await newContext.newContext();
  try {
    const base = `${KEYCLOAK}/realms/${REALM}/protocol/openid-connect`;
    const redirect = "http://localhost:3000/callback";
    const verifier = randomBytes(32).toString("base64url");
    const page = await session.get(`${base}/auth`, {
      params: {
        client_id: CLIENT_ID, redirect_uri: redirect, response_type: "code", scope: "openid email profile",
        code_challenge: createHash("sha256").update(verifier).digest("base64url"), code_challenge_method: "S256",
      },
    });
    const action = (await page.text()).match(/action="([^"]+)"/)?.[1];
    if (!action) throw new Error(`no login form for ${email}: ${page.status()}`);
    const submitted = await session.post(action.replace(/&amp;/g, "&"), {
      form: { username: email, password, credentialId: "" }, maxRedirects: 0,
    });
    const code = new URL(submitted.headers()["location"] ?? redirect).searchParams.get("code");
    if (!code) throw new Error(`login failed for ${email}: ${submitted.status()}`);
    const res = await session.post(`${base}/token`, {
      form: { grant_type: "authorization_code", client_id: CLIENT_ID, code, redirect_uri: redirect, code_verifier: verifier },
    });
    if (res.status() !== 200) throw new Error(`token exchange failed for ${email}: ${res.status()}`);
    return (await res.json()).access_token;
  } finally {
    await session.dispose();
  }
}

export const demoToken = (request: APIRequestContext, role: DemoRole) =>
  tokenFor(request, DEMO.users[role].email, DEMO_PASSWORD());

export function claims(token: string): Record<string, any> {
  return JSON.parse(Buffer.from(token.split(".")[1], "base64url").toString("utf8"));
}

async function adminToken(request: APIRequestContext): Promise<string> {
  const res = await request.post(`${KEYCLOAK}/realms/master/protocol/openid-connect/token`, {
    form: { grant_type: "password", client_id: "admin-cli", username: "admin", password: KEYCLOAK_ADMIN_PASSWORD() },
  });
  if (res.status() !== 200) throw new Error(`Keycloak admin login failed: ${res.status()}`);
  return (await res.json()).access_token;
}

/**
 * Creates an account directly in Keycloak (as if made in the admin console), bypassing the application,
 * so it has no row in the application's database. Returns its id.
 */
export async function createKeycloakOnlyUser(
  request: APIRequestContext, email: string, password: string, realmRole = "ATTENDEE",
): Promise<string> {
  const headers = { Authorization: `Bearer ${await adminToken(request)}` };
  const create = await request.post(`${KEYCLOAK}/admin/realms/${REALM}/users`, {
    headers,
    data: {
      username: email, email, firstName: "Console", lastName: "Created", enabled: true, emailVerified: true,
      credentials: [{ type: "password", value: password, temporary: false }],
    },
  });
  if (create.status() !== 201) throw new Error(`could not create Keycloak user: ${create.status()} ${await create.text()}`);
  const id = create.headers()["location"].split("/").pop()!;
  const role = await (await request.get(`${KEYCLOAK}/admin/realms/${REALM}/roles/${realmRole}`, { headers })).json();
  const map = await request.post(`${KEYCLOAK}/admin/realms/${REALM}/users/${id}/role-mappings/realm`, { headers, data: [role] });
  if (map.status() !== 204) throw new Error(`could not map role: ${map.status()} ${await map.text()}`);
  return id;
}
