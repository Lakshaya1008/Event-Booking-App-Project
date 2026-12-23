import { APIRequestContext } from "@playwright/test";
import { randomUUID } from "node:crypto";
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
  return `${prefix}.${randomUUID()}@e2e.example`;
}

/** Made up for each run, for the throwaway accounts the tests create. */
export const STRONG_PASSWORD = `Aa1!${randomUUID()}`;
