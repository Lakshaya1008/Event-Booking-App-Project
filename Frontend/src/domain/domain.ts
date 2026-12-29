import type { components } from "./api-types";

// These shapes come from the API through openapi.json. `npm run generate:types` refreshes them.
type Api = components["schemas"];

/** The one shape of every API error. `message` is ready to show; `code` is for behaviour. */
// written by hand: the API's own description does not list its errors
export interface ErrorResponse {
  code: string;
  message: string;
  requestId?: string;
  fieldErrors?: { field: string; message: string }[];
}

export const isErrorResponse = (obj: unknown): obj is ErrorResponse => {
  return (
    obj !== null &&
    typeof obj === "object" &&
    typeof (obj as Record<string, unknown>).code === "string" &&
    typeof (obj as Record<string, unknown>).message === "string"
  );
};

/** Names for the API's fixed values. The build fails if one is missing or unknown. */
type Names<T extends string> = { [K in T]: K };

export type EventStatusEnum = Api["GetEventDetailsResponseDto"]["status"];
export const EventStatusEnum: Names<EventStatusEnum> = {
  DRAFT: "DRAFT",
  PUBLISHED: "PUBLISHED",
  CANCELLED: "CANCELLED",
  COMPLETED: "COMPLETED",
};

export type TicketStatus = Api["GetTicketResponseDto"]["status"];
export const TicketStatus: Names<TicketStatus> = {
  PURCHASED: "PURCHASED",
  VALIDATED: "VALIDATED",
  CANCELLED: "CANCELLED",
};

export type TicketValidationMethod = Api["TicketValidationRequestDto"]["method"];
export const TicketValidationMethod: Names<TicketValidationMethod> = {
  QR_SCAN: "QR_SCAN",
  MANUAL: "MANUAL",
};

export type TicketValidationStatus =
  Api["TicketValidationResponseDto"]["status"];
export const TicketValidationStatus: Names<TicketValidationStatus> = {
  VALID: "VALID",
  INVALID: "INVALID",
  EXPIRED: "EXPIRED",
};

/** One page of a list */
export type SpringBootPagination<T> = Omit<
  Api["PageListEventResponseDto"],
  "content"
> & { content: T[] };

// the form may send no dates: the server then says which one is missing
export type CreateEventRequest = Omit<
  Api["CreateEventRequestDto"],
  "start" | "end"
> &
  Partial<Pick<Api["CreateEventRequestDto"], "start" | "end">>;
export type UpdateEventRequest = Api["UpdateEventRequestDto"];
export type EventSummary = Api["ListEventResponseDto"];
export type EventDetails = Api["GetEventDetailsResponseDto"];
export type PublishedEventSummary = Api["ListPublishedEventResponseDto"];
export type PublishedEventDetails = Api["GetPublishedEventDetailsResponseDto"];
export type PublishedEventTicketTypeDetails =
  Api["GetPublishedEventDetailsTicketTypesResponseDto"];

export type CreateTicketTypeRequest = Api["CreateTicketTypeRequestDto"];
export type UpdateTicketTypeRequest = Api["UpdateTicketTypeRequestDto"];
export type TicketTypeResponse = Api["CreateTicketTypeResponseDto"];

export type TicketSummary = Api["ListTicketResponseDto"];
export type TicketDetails = Api["GetTicketResponseDto"];
export type PurchaseTicketRequest = Api["PurchaseTicketRequestDto"];
export type TicketValidationRequest = Api["TicketValidationRequestDto"];
export type TicketValidationResponse = Api["TicketValidationResponseDto"];

export type SalesDashboard = Api["SalesDashboardDto"];
export type AttendeesReport = Api["AttendeesReportDto"];
