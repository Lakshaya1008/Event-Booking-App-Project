import NavBar from "@/components/nav-bar";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Calendar } from "@/components/ui/calendar";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import {
  Popover,
  PopoverContent,
  PopoverTrigger,
} from "@/components/ui/popover";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { Textarea } from "@/components/ui/textarea";
import {
  CreateEventRequest,
  CreateTicketTypeRequest,
  EventDetails,
  EventStatusEnum,
  TicketTypeResponse,
  UpdateEventRequest,
  UpdateTicketTypeRequest,
} from "@/domain/domain";
import { createEvent, getEvent, updateEvent, createTicketType, updateTicketType, deleteTicketType } from "@/lib/api";
import {
  fromIndiaClock,
  indiaTimeOfDay,
  toIndiaClock,
  toIndiaDay,
} from "@/lib/time";
import { format } from "date-fns";
import {
  AlertCircle,
  CalendarIcon,
  Edit,
  Plus,
  Ticket,
  Trash,
} from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useAuth } from "react-oidc-context";
import { useNavigate, useParams } from "react-router";

interface DateTimeSelectProperties {
  date: Date | undefined;
  setDate: (date: Date) => void;
  time: string | undefined;
  setTime: (time: string) => void;
  enabled: boolean;
  setEnabled: (isEnabled: boolean) => void;
}

const DateTimeSelect: React.FC<DateTimeSelectProperties> = ({
  date,
  setDate,
  time,
  setTime,
  enabled,
  setEnabled,
}) => {
  return (
    <div className="flex gap-2 items-center">
      <Switch checked={enabled} onCheckedChange={setEnabled} />

      {enabled && (
        <div className="w-full flex gap-2">
          {/* Date */}
          <Popover>
            <PopoverTrigger asChild>
              <Button variant="outline">
                <CalendarIcon />
                {date ? format(date, "PPP") : <span>Pick a Date</span>}
              </Button>
            </PopoverTrigger>
            <PopoverContent className="w-auto p-0" align="start">
              <Calendar
                mode="single"
                selected={date}
                defaultMonth={date}
                onSelect={(selectedDate) => {
                  if (!selectedDate) {
                    return;
                  }
                  setDate(selectedDate);
                }}
                className="rounded-md border shadow"
              />
            </PopoverContent>
          </Popover>
          {/* Time */}
          <div className="flex gap-2 items-center">
            <Input
              type="time"
              className="w-[90px] bg-card text-foreground border-border border"
              value={time}
              onChange={(e) => setTime(e.target.value)}
            />
          </div>
        </div>
      )}
    </div>
  );
};

const generateTempId = () => `temp_${crypto.randomUUID()}`;
const isTempId = (id: string | undefined) => id && id.startsWith("temp_");

interface TicketTypeData {
  id: string | undefined;
  name: string;
  price: number;
  totalAvailable?: number;
  description?: string;
}

const toTicketTypeData = (
  ticketType: Omit<TicketTypeResponse, "createdAt" | "updatedAt">,
): TicketTypeData => ({
  id: ticketType.id,
  name: ticketType.name,
  price: ticketType.price,
  totalAvailable: ticketType.totalAvailable ?? undefined,
  description: ticketType.description ?? undefined,
});

type SavedTicketType = Omit<TicketTypeResponse, "createdAt" | "updatedAt">;

// what Update writes over, in a form two reads of the event can be compared in
const savedFields = (event: EventDetails) =>
  JSON.stringify([
    event.name,
    event.start,
    event.end,
    event.venue,
    event.salesStart,
    event.salesEnd,
    event.status,
    [...event.ticketTypes]
      .sort((a, b) => a.id.localeCompare(b.id))
      .map((t) => [t.id, t.name, t.price, t.description ?? null, t.totalAvailable ?? null]),
  ]);

interface EventData {
  id: string | undefined;
  name: string;
  startDate: Date | undefined;
  startTime: string | undefined;
  endDate: Date | undefined;
  endTime: string | undefined;
  venueDetails: string;
  salesStartDate: Date | undefined;
  salesStartTime: string | undefined;
  salesEndDate: Date | undefined;
  salesEndTime: string | undefined;
  ticketTypes: TicketTypeData[];
  status: EventStatusEnum;
  createdAt: string | undefined;
  updatedAt: string | undefined;
}

const DashboardManageEventPage: React.FC = () => {
  const { isLoading, user } = useAuth();
  const { id } = useParams();
  const isEditMode = !!id;
  const navigate = useNavigate();

  const [eventData, setEventData] = useState<EventData>({
    id: undefined,
    name: "",
    startDate: undefined,
    startTime: undefined,
    endDate: undefined,
    endTime: undefined,
    venueDetails: "",
    salesStartDate: undefined,
    salesStartTime: undefined,
    salesEndDate: undefined,
    salesEndTime: undefined,
    ticketTypes: [],
    status: EventStatusEnum.DRAFT,
    createdAt: undefined,
    updatedAt: undefined,
  });

  const [currentTicketType, setCurrentTicketType] = useState<
    TicketTypeData | undefined
  >();

  const [dialogOpen, setDialogOpen] = useState(false);
  const [isSavingTicketType, setIsSavingTicketType] = useState(false);

  const [eventDateEnabled, setEventDateEnabled] = useState(false);
  const [eventSalesDateEnabled, setEventSalesDateEnabled] = useState(false);

  const [error, setError] = useState<string | undefined>();

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const updateField = (field: keyof EventData, value: any) => {
    setEventData((prev) => ({ ...prev, [field]: value }));
  };

  // the event as the server had it when the form was filled
  const loaded = useRef<EventDetails>(undefined);
  // the user's own ticket type saves are not somebody else's change
  const rememberTicketTypes = (
    change: (saved: EventDetails["ticketTypes"]) => SavedTicketType[],
  ) => {
    if (!loaded.current) return;
    loaded.current = {
      ...loaded.current,
      ticketTypes: change(loaded.current.ticketTypes) as EventDetails["ticketTypes"],
    };
  };

  const accessToken = user?.access_token;
  // sign-in renews itself every few minutes: loading again then would wipe what was typed
  const isLoaded = eventData.id === id;
  useEffect(() => {
    if (isEditMode && !isLoading && accessToken && !isLoaded) {
      let isOutdated = false;
      const fetchEvent = async () => {
        const event: EventDetails = await getEvent(accessToken, id);
        if (isOutdated) return;
        loaded.current = event;
        setEventData({
          id: event.id,
          name: event.name,
          startDate: event.start ? toIndiaDay(event.start) : undefined,
          startTime: event.start
            ? indiaTimeOfDay(event.start)
            : undefined,
          endDate: event.end ? toIndiaDay(event.end) : undefined,
          endTime: event.end
            ? indiaTimeOfDay(event.end)
            : undefined,
          venueDetails: event.venue,
          salesStartDate: event.salesStart ? toIndiaDay(event.salesStart) : undefined,
          salesStartTime: event.salesStart
            ? indiaTimeOfDay(event.salesStart)
            : undefined,
          salesEndDate: event.salesEnd ? toIndiaDay(event.salesEnd) : undefined,
          salesEndTime: event.salesEnd
            ? indiaTimeOfDay(event.salesEnd)
            : undefined,
          status: event.status,
          ticketTypes: event.ticketTypes.map(toTicketTypeData),
          createdAt: event.createdAt,
          updatedAt: event.updatedAt,
        });
        setEventDateEnabled(!!(event.start || event.end));
        setEventSalesDateEnabled(!!(event.salesStart || event.salesEnd));
      };
      fetchEvent();
      return () => {
        isOutdated = true;
      };
    }
  }, [id, accessToken, isEditMode, isLoading, isLoaded]);

  const handleEventUpdateSubmit = async (accessToken: string, id: string) => {
    const ticketTypes: UpdateTicketTypeRequest[] = eventData.ticketTypes.map(
      (ticketType) => {
        return {
          id: isTempId(ticketType.id) ? undefined : ticketType.id,
          name: ticketType.name,
          price: ticketType.price,
          description: ticketType.description,
          totalAvailable: ticketType.totalAvailable,
        };
      },
    );

    const request: UpdateEventRequest = {
      id: id,
      name: eventData.name,
      start:
        eventData.startDate && eventData.startTime
          ? fromIndiaClock(eventData.startDate, eventData.startTime).toISOString()
          : undefined,
      end:
        eventData.endDate && eventData.endTime
          ? fromIndiaClock(eventData.endDate, eventData.endTime).toISOString()
          : undefined,
      venue: eventData.venueDetails,
      salesStart:
        eventData.salesStartDate && eventData.salesStartTime
          ? fromIndiaClock(eventData.salesStartDate, eventData.salesStartTime).toISOString()
          : undefined,
      salesEnd:
        eventData.salesEndDate && eventData.salesEndTime
          ? fromIndiaClock(eventData.salesEndDate, eventData.salesEndTime).toISOString()
          : undefined,
      status: eventData.status,
      ticketTypes: ticketTypes,
    };

    try {
      // shortcut: a change saved between this read and the PUT is still overwritten;
      // closing that needs a version number the server checks
      const current = await getEvent(accessToken, id);
      if (!loaded.current || savedFields(current) !== savedFields(loaded.current)) {
        setError(
          "This event was changed after you opened it, so nothing was saved. Copy what you typed, then reload the page.",
        );
        return;
      }
      await updateEvent(accessToken, id, request);
      navigate("/dashboard/events");
    } catch (err) {
      if (err instanceof Error) {
        setError(err.message);
      } else if (typeof err === "string") {
        setError(err);
      } else {
        setError("An unknown error occurred");
      }
    }
  };

  const handleEventCreateSubmit = async (accessToken: string) => {
    const ticketTypes: CreateTicketTypeRequest[] = eventData.ticketTypes.map(
      (ticketType) => {
        return {
          name: ticketType.name,
          price: ticketType.price,
          description: ticketType.description,
          totalAvailable: ticketType.totalAvailable,
        };
      },
    );

    const request: CreateEventRequest = {
      name: eventData.name,
      start:
        eventData.startDate && eventData.startTime
          ? fromIndiaClock(eventData.startDate, eventData.startTime).toISOString()
          : undefined,
      end:
        eventData.endDate && eventData.endTime
          ? fromIndiaClock(eventData.endDate, eventData.endTime).toISOString()
          : undefined,
      venue: eventData.venueDetails,
      salesStart:
        eventData.salesStartDate && eventData.salesStartTime
          ? fromIndiaClock(eventData.salesStartDate, eventData.salesStartTime).toISOString()
          : undefined,
      salesEnd:
        eventData.salesEndDate && eventData.salesEndTime
          ? fromIndiaClock(eventData.salesEndDate, eventData.salesEndTime).toISOString()
          : undefined,
      ticketTypes: ticketTypes,
    };

    try {
      await createEvent(accessToken, request);
      navigate("/dashboard/events");
    } catch (err) {
      if (err instanceof Error) {
        setError(err.message);
      } else if (typeof err === "string") {
        setError(err);
      } else {
        setError("An unknown error occurred");
      }
    }
  };

  const handleFormSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(undefined);

    if (isLoading || !user || !user.access_token) {
      console.error("User not found!");
      return;
    }

    if (isEditMode) {
      if (!eventData.id) {
        setError("Event does not have an ID");
        return;
      }
      await handleEventUpdateSubmit(user.access_token, eventData.id);
    } else {
      await handleEventCreateSubmit(user.access_token);
    }
  };

  const handleAddTicketType = () => {
    setCurrentTicketType({
      id: undefined,
      name: "",
      price: 0,
      totalAvailable: 0,
      description: "",
    });
    setDialogOpen(true);
  };

  const handleSaveTicketType = async () => {
    if (!currentTicketType) {
      return;
    }

    // If editing an existing event, persist via Ticket Type APIs
    if (isEditMode && eventData.id && !isLoading && user?.access_token) {
      const details = {
        name: currentTicketType.name,
        price: currentTicketType.price,
        description: currentTicketType.description,
        totalAvailable: currentTicketType.totalAvailable,
      };
      try {
        setError(undefined);
        setIsSavingTicketType(true);
        if (!currentTicketType.id || isTempId(currentTicketType.id)) {
          const reply = await createTicketType(user.access_token, eventData.id, details);
          rememberTicketTypes((saved) => [...saved, reply]);
          const created = toTicketTypeData(reply);
          setEventData((prev) => ({
            ...prev,
            ticketTypes: [...prev.ticketTypes, created],
          }));
        } else {
          const reply = await updateTicketType(
            user.access_token,
            eventData.id,
            currentTicketType.id,
            { id: currentTicketType.id, ...details },
          );
          rememberTicketTypes((saved) =>
            saved.map((t) => (t.id === reply.id ? reply : t)),
          );
          const updated = toTicketTypeData(reply);
          setEventData((prev) => ({
            ...prev,
            ticketTypes: prev.ticketTypes.map((t) =>
              t.id === updated.id ? updated : t,
            ),
          }));
        }
        setDialogOpen(false);
      } catch (err) {
        if (err instanceof Error) setError(err.message);
        else if (typeof err === "string") setError(err);
        else setError("An unknown error occurred");
      } finally {
        setIsSavingTicketType(false);
      }
      return;
    }

    // Create mode: apply locally
    const newTicketTypes = [...eventData.ticketTypes];
    if (currentTicketType.id) {
      const index = newTicketTypes.findIndex((t) => t.id === currentTicketType.id);
      if (index !== -1) newTicketTypes[index] = currentTicketType;
    } else {
      newTicketTypes.push({ ...currentTicketType, id: generateTempId() });
    }
    updateField("ticketTypes", newTicketTypes);
    setDialogOpen(false);
  };

  const handleEditTicketType = (ticketType: TicketTypeData) => {
    setCurrentTicketType(ticketType);
    setDialogOpen(true);
  };

  const handleDeleteTicketType = async (id: string | undefined) => {
    if (!id) {
      return;
    }

    // If editing an existing event and this is a persisted ticket type, delete via API
    if (isEditMode && eventData.id && !isTempId(id) && user?.access_token) {
      try {
        setError(undefined);
        await deleteTicketType(user.access_token, eventData.id, id);
        rememberTicketTypes((saved) => saved.filter((t) => t.id !== id));
        setEventData((prev) => ({
          ...prev,
          ticketTypes: prev.ticketTypes.filter((t) => t.id !== id),
        }));
      } catch (err) {
        if (err instanceof Error) setError(err.message);
        else if (typeof err === "string") setError(err);
        else setError("An unknown error occurred");
      }
      return;
    }

    // Otherwise remove locally
    updateField("ticketTypes", eventData.ticketTypes.filter((t) => t.id !== id));
  };

  return (
    <div className="min-h-screen bg-background text-foreground">
      <NavBar />
      <div className="container mx-auto px-4 py-8 max-w-xl">
        <div className="mb-6">
          <h1 className="text-2xl font-bold">
            {isEditMode ? "Edit Event" : "Create a New Event"}
          </h1>
          {isEditMode ? (
            <>
              {eventData.id && (
                <p className="text-sm text-muted-foreground">ID: {eventData.id}</p>
              )}
              {eventData.createdAt && (
                <p className="text-sm text-muted-foreground">
                  Created At: {format(toIndiaClock(eventData.createdAt), "PPP")}
                </p>
              )}
              {eventData.updatedAt && (
                <p className="text-sm text-muted-foreground">
                  Updated At: {format(toIndiaClock(eventData.updatedAt), "PPP")}
                </p>
              )}
            </>
          ) : (
            <p>Fill out the form below to create your event</p>
          )}
        </div>

        <form onSubmit={handleFormSubmit} className="space-y-4">
          {/* Event Name */}
          <div>
            <div>
              <label htmlFor="event-name" className="text-sm font-medium">
                Event Name
              </label>
              <Input
                id="event-name"
                className="bg-card border-border text-foreground"
                placeholder="Event Name"
                value={eventData.name}
                onChange={(e) => updateField("name", e.target.value)}
                required
              />
            </div>
            <p className="text-muted-foreground text-xs">
              This is the public name of your event.
            </p>
          </div>

          {/* Event Start Date Time */}
          <div>
            <label className="text-sm font-medium">Event Start</label>
            <DateTimeSelect
              date={eventData.startDate}
              setDate={(date) => updateField("startDate", date)}
              time={eventData.startTime}
              setTime={(time) => updateField("startTime", time)}
              enabled={eventDateEnabled}
              setEnabled={setEventDateEnabled}
            />
            <p className="text-muted-foreground text-xs">
              The date and time that the event starts.
            </p>
          </div>

          {/* Event End Date Time */}
          <div>
            <label className="text-sm font-medium">Event End</label>
            <DateTimeSelect
              date={eventData.endDate}
              setDate={(date) => updateField("endDate", date)}
              time={eventData.endTime}
              setTime={(time) => updateField("endTime", time)}
              enabled={eventDateEnabled}
              setEnabled={setEventDateEnabled}
            />
            <p className="text-muted-foreground text-xs">
              The date and time that the event ends.
            </p>
          </div>

          <div>
            <label htmlFor="venue-details" className="text-sm font-medium">
              Venue Details
            </label>
            <Textarea
              id="venue-details"
              className="bg-card border-border min-h-[100px]"
              value={eventData.venueDetails}
              onChange={(e) => updateField("venueDetails", e.target.value)}
            />
            <p className="text-muted-foreground text-xs">
              Details about the venue, please include as much detail as
              possible.
            </p>
          </div>

          {/* Event Sales Start Date Time */}
          <div>
            <label className="text-sm font-medium">Event Sales Start</label>
            <DateTimeSelect
              date={eventData.salesStartDate}
              setDate={(date) => updateField("salesStartDate", date)}
              time={eventData.salesStartTime}
              setTime={(time) => updateField("salesStartTime", time)}
              enabled={eventSalesDateEnabled}
              setEnabled={setEventSalesDateEnabled}
            />
            <p className="text-muted-foreground text-xs">
              The date and time that ticket are available to purchase for the
              event.
            </p>
          </div>

          {/* Event Sales End Date Time */}
          <div>
            <label className="text-sm font-medium">Event Sales End</label>
            <DateTimeSelect
              date={eventData.salesEndDate}
              setDate={(date) => updateField("salesEndDate", date)}
              time={eventData.salesEndTime}
              setTime={(time) => updateField("salesEndTime", time)}
              enabled={eventSalesDateEnabled}
              setEnabled={setEventSalesDateEnabled}
            />
            <p className="text-muted-foreground text-xs">
              The date and time that ticket are available to purchase for the
              event.
            </p>
          </div>

          {/* Ticket Types */}
          <div>
            <Card className="bg-card border-border text-foreground">
              <Dialog open={dialogOpen} onOpenChange={setDialogOpen}>
                <CardHeader>
                  <div className="flex justify-between">
                    <CardTitle className="flex gap-2 items-center text-sm">
                      <Ticket />
                      Ticket Types
                    </CardTitle>
                    <Button
                      type="button"
                      onClick={() => handleAddTicketType()}
                      variant="outline"
                    >
                      <Plus /> Add Ticket Type
                    </Button>
                  </div>
                </CardHeader>

                <CardContent className="space-y-2">
                  {eventData.ticketTypes.map((ticketType) => {
                    return (
                      <div className="bg-background w-full p-4 rounded-lg border border-border">
                        <div className="flex justify-between items-center">
                          {/* Left */}
                          <div>
                            <div className="flex gap-4">
                              <p className="text-small font-medium">
                                {ticketType.name}
                              </p>
                              <Badge
                                variant="outline"
                                className="font-normal text-xs"
                              >
                                ₹{ticketType.price}
                              </Badge>
                            </div>
                            {ticketType.totalAvailable && (
                              <p className="text-muted-foreground">
                                {ticketType.totalAvailable} tickets available
                              </p>
                            )}
                          </div>
                          {/* Right */}
                          <div className="flex gap-2">
                            <Button
                              type="button"
                              variant="ghost"
                              onClick={() => handleEditTicketType(ticketType)}
                            >
                              <Edit />
                            </Button>
                            <Button
                              type="button"
                              variant="ghost"
                              className="text-destructive"
                              onClick={() =>
                                handleDeleteTicketType(ticketType.id)
                              }
                            >
                              <Trash />
                            </Button>
                          </div>
                        </div>
                      </div>
                    );
                  })}
                </CardContent>
                <DialogContent className="bg-card border-border text-foreground">
                  <DialogHeader>
                    <DialogTitle>Add Ticket Type</DialogTitle>
                    <DialogDescription className="text-muted-foreground">
                      Please enter details of the ticket type
                    </DialogDescription>
                  </DialogHeader>

                  {/* Ticket Type Name */}
                  <div className="space-y-1">
                    <Label htmlFor="ticket-type-name">Name</Label>
                    <Input
                      id="ticket-type-name"
                      className="bg-background border-border"
                      value={currentTicketType?.name}
                      onChange={(e) =>
                        setCurrentTicketType(
                          currentTicketType
                            ? { ...currentTicketType, name: e.target.value }
                            : undefined,
                        )
                      }
                      placeholder="e.g General Admission, VIP, etc."
                    />
                  </div>

                  <div className="flex gap-4">
                    {/* Price */}
                    <div className="space-y-1 w-full">
                      <Label htmlFor="ticket-type-price">Price</Label>
                      <Input
                        id="ticket-type-price"
                        type="number"
                        value={currentTicketType?.price}
                        onChange={(e) =>
                          setCurrentTicketType(
                            currentTicketType
                              ? {
                                  ...currentTicketType,
                                  price: Number.parseFloat(e.target.value),
                                }
                              : undefined,
                          )
                        }
                        className="bg-background border-border"
                      />
                    </div>

                    {/* Total Available */}
                    <div className="space-y-1 w-full">
                      <Label htmlFor="ticket-type-total-available">
                        Total Available
                      </Label>
                      <Input
                        id="ticket-type-total-available"
                        type="number"
                        value={currentTicketType?.totalAvailable ?? ""}
                        onChange={(e) =>
                          setCurrentTicketType(
                            currentTicketType
                              ? {
                                  ...currentTicketType,
                                  totalAvailable: Number.parseFloat(
                                    e.target.value,
                                  ),
                                }
                              : undefined,
                          )
                        }
                        className="bg-background border-border"
                      />
                    </div>
                  </div>

                  {/* Ticket Type Description */}
                  <div className="space-y-1">
                    <Label htmlFor="ticket-type-description">Description</Label>
                    <Textarea
                      id="ticket-type-description"
                      className="bg-background border-border"
                      value={currentTicketType?.description ?? ""}
                      onChange={(e) =>
                        setCurrentTicketType(
                          currentTicketType
                            ? {
                                ...currentTicketType,
                                description: e.target.value,
                              }
                            : undefined,
                        )
                      }
                    />
                  </div>
                  <DialogFooter>
                    <Button
                      disabled={isSavingTicketType}
                      onClick={handleSaveTicketType}
                    >
                      Save
                    </Button>
                  </DialogFooter>
                </DialogContent>
              </Dialog>
            </Card>
          </div>

          {/* Status */}
          <div className="space-y-1">
            <Label>Status</Label>
            <Select
              value={eventData.status}
              onValueChange={(value) => updateField("status", value)}
            >
              <SelectTrigger className="w-[180px] bg-card border-border text-foreground">
                <SelectValue placeholder="Select Event Status" />
              </SelectTrigger>
              <SelectContent className="bg-card border-border text-foreground">
                <SelectItem value={EventStatusEnum.DRAFT}>Draft</SelectItem>
                <SelectItem value={EventStatusEnum.PUBLISHED}>
                  Published
                </SelectItem>
              </SelectContent>
            </Select>
            <p className="text-muted-foreground text-xs">
              Please select the status of the new event.
            </p>
          </div>

          {error && (
            <Alert variant="destructive" className="bg-card border-destructive">
              <AlertCircle className="h-4 w-4" />
              <AlertTitle>Error</AlertTitle>
              <AlertDescription>{error}</AlertDescription>
            </Alert>
          )}

          <div>
            <Button onClick={handleFormSubmit}>
              {isEditMode ? "Update" : "Submit"}
            </Button>
          </div>
        </form>
        {/* For Development Only */}
        {/* <p className="mt-8 font-mono text-foreground">{JSON.stringify(eventData)}</p> */}
      </div>
    </div>
  );
};

export default DashboardManageEventPage;
