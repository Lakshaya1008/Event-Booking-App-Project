import { APIRequestContext } from "@playwright/test";
import { API } from "./env";

export const auth = (token: string) => ({ Authorization: `Bearer ${token}` });

export async function get(request: APIRequestContext, path: string, token?: string) {
  return request.get(`${API}${path}`, { headers: token ? auth(token) : {} });
}

export async function post(request: APIRequestContext, path: string, token: string | undefined, data?: unknown) {
  return request.post(`${API}${path}`, { headers: token ? auth(token) : {}, data });
}

export async function purchase(request: APIRequestContext, token: string, eventId: string, typeId: string, quantity = 1) {
  return post(request, `/api/v1/events/${eventId}/ticket-types/${typeId}/tickets`, token, { quantity });
}

export function uniqueEmail(prefix: string): string {
  return `${prefix}.${Date.now()}.${Math.floor(Math.random() * 1e6)}@e2e.example`;
}

export const STRONG_PASSWORD = "E2e-Passw0rd-Strong!";
