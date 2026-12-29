import {
  CreateEventRequest,
  EventDetails,
  EventSummary,
  ErrorResponse,
  isErrorResponse,
  PublishedEventDetails,
  PublishedEventSummary,
  SpringBootPagination,
  TicketDetails,
  TicketSummary,
  TicketValidationRequest,
  TicketValidationResponse,
  UpdateEventRequest,
  PurchaseTicketRequest,
  SalesDashboard,
  AttendeesReport,
  TicketTypeResponse,
  CreateTicketTypeRequest,
  UpdateTicketTypeRequest,
} from "@/domain/domain";

/** Every failed call. `message` is ready to show; `status` (0 = no reply) and `code` are for behaviour. */
export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code?: string,
  ) {
    super(message);
  }
}

export const SESSION_ENDED = "session-ended";

// The backend's message, with a note for each wrong field, and a reference to quote if something broke
function extractErrorMessage(body: ErrorResponse): string {
  const { code, message, requestId, fieldErrors } = body;
  const notes = (fieldErrors ?? []).map((e) => `${e.field}: ${e.message}`);
  const reference =
    code === "INTERNAL_ERROR" && requestId
      ? `Reference: ${requestId.slice(0, 8)}`
      : "";
  return [message, ...notes, reference].filter(Boolean).join(" ");
}

const UNAVAILABLE =
  "We're having trouble right now. Try again in a few minutes.";

// a save whose reply was lost may have happened: trying again blind could buy or create it twice
const UNCONFIRMED =
  "We couldn't confirm that this went through. Check My Tickets or your list before trying again.";
// door staff cannot look anything up; scanning again is their check
const UNCONFIRMED_SCAN =
  'We couldn\'t confirm this check-in. Scan again: "already used" may mean the first scan went through.';
const saves = new WeakMap<Response, string>();

// a server that never answers would otherwise leave the page waiting for good
// shortcut: one limit for every call, downloads included; give downloads their own if reports grow large
const TIMEOUT_MS = 30_000;

async function request(
  path: string,
  {
    token,
    method = "GET",
    body,
    lostReply = UNCONFIRMED,
  }: {
    token?: string;
    method?: string;
    body?: unknown;
    lostReply?: string;
  } = {},
): Promise<Response> {
  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers: {
        ...(token && { Authorization: `Bearer ${token}` }),
        ...(body !== undefined && { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch {
    throw new ApiError(
      method === "GET"
        ? "Couldn't reach the server. Check your connection and try again."
        : lostReply,
      0,
    );
  }
  if (method !== "GET") saves.set(response, lostReply);
  // a Wi-Fi sign-in page or a proxy can answer 200 for the server; a save must not look done
  if (
    response.ok &&
    !response.headers.get("content-type")?.includes("text/html")
  )
    return response;

  // a proxy or a crashed server can answer with HTML instead of the error shape
  const error: unknown = await response.json().catch(() => undefined);
  const code = isErrorResponse(error) ? error.code : undefined;
  // an account with no record here is refused however often it signs in: show why instead
  if (response.status === 401 && code !== "ACCOUNT_NOT_SET_UP")
    window.dispatchEvent(new CustomEvent(SESSION_ENDED, { detail: token }));
  if (isErrorResponse(error)) {
    throw new ApiError(extractErrorMessage(error), response.status, error.code);
  }
  // below 500 the server turned it down, so nothing was saved
  const unknown =
    saves.has(response) && (response.ok || response.status >= 500);
  throw new ApiError(unknown ? lostReply : UNAVAILABLE, response.status);
}

// a reply can claim success and still be cut off, or be a proxy's own page
async function read<T>(
  reply: Promise<Response>,
  body: (response: Response) => Promise<T>,
): Promise<T> {
  const response = await reply;
  return body(response).catch(() => {
    throw new ApiError(saves.get(response) ?? UNAVAILABLE, response.status);
  });
}

const json = <T>(reply: Promise<Response>) =>
  read<T>(reply, (response) => response.json() as Promise<T>);

/** `?page=…&size=…` with an optional sort */
const paging = (page: number, size: number, sort?: string) =>
  `page=${page}&size=${size}${sort ? `&sort=${encodeURIComponent(sort)}` : ""}`;

export const createEvent = async (
  accessToken: string,
  request_: CreateEventRequest,
): Promise<void> => {
  await request("/api/v1/events", {
    token: accessToken,
    method: "POST",
    body: request_,
  });
};

export const updateEvent = async (
  accessToken: string,
  id: string,
  request_: UpdateEventRequest,
): Promise<void> => {
  await request(`/api/v1/events/${id}`, {
    token: accessToken,
    method: "PUT",
    body: request_,
  });
};

export const listEvents = async (
  accessToken: string,
  page: number,
  size: number = 2,
  sort?: string,
): Promise<SpringBootPagination<EventSummary>> => {
  return json(
    request(`/api/v1/events?${paging(page, size, sort)}`, {
      token: accessToken,
    }),
  );
};

export const getEvent = async (
  accessToken: string,
  id: string,
): Promise<EventDetails> => {
  return json(request(`/api/v1/events/${id}`, { token: accessToken }));
};

export const deleteEvent = async (
  accessToken: string,
  id: string,
): Promise<void> => {
  await request(`/api/v1/events/${id}`, {
    token: accessToken,
    method: "DELETE",
  });
};

export const listPublishedEvents = async (
  accessToken: string | undefined,
  page: number,
  size: number = 4,
  sort?: string,
): Promise<SpringBootPagination<PublishedEventSummary>> => {
  return json(
    request(`/api/v1/published-events?${paging(page, size, sort)}`, {
      token: accessToken,
    }),
  );
};

export const searchPublishedEvents = async (
  accessToken: string | undefined,
  query: string,
  page: number,
  size: number = 4,
  sort?: string,
): Promise<SpringBootPagination<PublishedEventSummary>> => {
  return json(
    request(
      `/api/v1/published-events?q=${encodeURIComponent(query)}&${paging(page, size, sort)}`,
      {
        token: accessToken,
      },
    ),
  );
};

export const getPublishedEvent = async (
  id: string,
): Promise<PublishedEventDetails> => {
  return json(request(`/api/v1/published-events/${id}`));
};

export const purchaseTicket = async (
  accessToken: string,
  eventId: string,
  ticketTypeId: string,
  quantity: number = 1,
): Promise<TicketDetails[]> => {
  const body: PurchaseTicketRequest = { quantity };
  return json(
    request(`/api/v1/events/${eventId}/ticket-types/${ticketTypeId}/tickets`, {
      token: accessToken,
      method: "POST",
      body,
    }),
  );
};

export const listTickets = async (
  accessToken: string,
  page: number,
  size: number = 8,
  sort?: string,
): Promise<SpringBootPagination<TicketSummary>> => {
  return json(
    request(`/api/v1/tickets?${paging(page, size, sort)}`, {
      token: accessToken,
    }),
  );
};

export const getTicket = async (
  accessToken: string,
  id: string,
): Promise<TicketDetails> => {
  return json(request(`/api/v1/tickets/${id}`, { token: accessToken }));
};

export const getTicketQr = async (
  accessToken: string,
  id: string,
): Promise<Blob> => {
  return read(
    request(`/api/v1/tickets/${id}/qr-codes`, { token: accessToken }),
    (response) => response.blob(),
  );
};

export const validateTicket = async (
  accessToken: string,
  request_: TicketValidationRequest,
): Promise<TicketValidationResponse> => {
  return json(
    request("/api/v1/ticket-validations", {
      token: accessToken,
      method: "POST",
      lostReply: UNCONFIRMED_SCAN,
      body: request_,
    }),
  );
};

export const getSalesDashboard = async (
  accessToken: string,
  eventId: string,
): Promise<SalesDashboard> => {
  return json(
    request(`/api/v1/events/${eventId}/sales-dashboard`, {
      token: accessToken,
    }),
  );
};

export const getAttendeesReport = async (
  accessToken: string,
  eventId: string,
): Promise<AttendeesReport> => {
  return json(
    request(`/api/v1/events/${eventId}/attendees-report`, {
      token: accessToken,
    }),
  );
};

export const createTicketType = async (
  accessToken: string,
  eventId: string,
  request_: CreateTicketTypeRequest,
): Promise<TicketTypeResponse> => {
  return json(
    request(`/api/v1/events/${eventId}/ticket-types`, {
      token: accessToken,
      method: "POST",
      body: request_,
    }),
  );
};

export const listTicketTypes = async (
  accessToken: string,
  eventId: string,
): Promise<TicketTypeResponse[]> => {
  return json(
    request(`/api/v1/events/${eventId}/ticket-types`, { token: accessToken }),
  );
};

export const getTicketType = async (
  accessToken: string,
  eventId: string,
  ticketTypeId: string,
): Promise<TicketTypeResponse> => {
  return json(
    request(`/api/v1/events/${eventId}/ticket-types/${ticketTypeId}`, {
      token: accessToken,
    }),
  );
};

export const updateTicketType = async (
  accessToken: string,
  eventId: string,
  ticketTypeId: string,
  request_: UpdateTicketTypeRequest,
): Promise<TicketTypeResponse> => {
  return json(
    request(`/api/v1/events/${eventId}/ticket-types/${ticketTypeId}`, {
      token: accessToken,
      method: "PUT",
      body: request_,
    }),
  );
};

export const deleteTicketType = async (
  accessToken: string,
  eventId: string,
  ticketTypeId: string,
): Promise<void> => {
  await request(`/api/v1/events/${eventId}/ticket-types/${ticketTypeId}`, {
    token: accessToken,
    method: "DELETE",
  });
};

export const getEventValidations = async (
  accessToken: string,
  eventId: string,
  page: number = 0,
  size: number = 20,
  sort?: string,
): Promise<SpringBootPagination<TicketValidationResponse>> => {
  return json(
    request(
      `/api/v1/ticket-validations/events/${eventId}?${paging(page, size, sort)}`,
      { token: accessToken },
    ),
  );
};

export const getTicketValidations = async (
  accessToken: string,
  ticketId: string,
): Promise<TicketValidationResponse[]> => {
  return json(
    request(`/api/v1/ticket-validations/tickets/${ticketId}`, {
      token: accessToken,
    }),
  );
};
