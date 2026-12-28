import { TicketDetails, TicketStatus } from "@/domain/domain";
import { getTicket, getTicketQr } from "@/lib/api";
import { format } from "date-fns";
import { toIndiaClock } from "@/lib/time";
import { Calendar, MapPin, Tag, RefreshCw } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useAuth } from "react-oidc-context";
import { useParams } from "react-router";
import { Button } from "@/components/ui/button";

const DashboardViewTicketPage: React.FC = () => {
  const [ticket, setTicket] = useState<TicketDetails | undefined>();
  const [qrCodeUrl, setQrCodeUrl] = useState<string | undefined>();
  const [isQrLoading, setIsQrCodeLoading] = useState(true);
  const [isTicketLoading, setIsTicketLoading] = useState(true);
  const [error, setError] = useState<string | undefined>();
  const [qrError, setQrError] = useState<string | undefined>();

  // set once the page is left, so a late QR reply is dropped
  const isGone = useRef(false);
  useEffect(() => {
    isGone.current = false;
    return () => {
      isGone.current = true;
    };
  }, []);

  const { id } = useParams();
  const { isLoading, user } = useAuth();

  const fetchTicketData = async (accessToken: string, ticketId: string) => {
    try {
      setIsTicketLoading(true);
      setError(undefined);
      const ticketData = await getTicket(accessToken, ticketId);
      setTicket(ticketData);
    } catch (err) {
      if (err instanceof Error) {
        setError(err.message);
      } else if (typeof err === "string") {
        setError(err);
      } else {
        setError("Failed to fetch ticket details");
      }
    } finally {
      setIsTicketLoading(false);
    }
  };

  const fetchQrCode = async (accessToken: string, ticketId: string) => {
    try {
      setIsQrCodeLoading(true);
      setQrError(undefined);
      
      const qrBlob = await getTicketQr(accessToken, ticketId);
      if (isGone.current) return;
      const newQrUrl = URL.createObjectURL(qrBlob);
      setQrCodeUrl(newQrUrl);
    } catch (err) {
      if (err instanceof Error) {
        setQrError(err.message);
      } else if (typeof err === "string") {
        setQrError(err);
      } else {
        setQrError("Failed to fetch QR code");
      }
    } finally {
      setIsQrCodeLoading(false);
    }
  };

  useEffect(() => {
    if (isLoading || !user?.access_token || !id) {
      return;
    }

    const fetchData = async () => {
      await fetchTicketData(user.access_token, id);
      await fetchQrCode(user.access_token, id);
    };

    fetchData();
  }, [user?.access_token, isLoading, id]);

  // frees the old image when a new one replaces it, and the last one on leaving the page
  useEffect(() => {
    if (!qrCodeUrl) return;
    return () => URL.revokeObjectURL(qrCodeUrl);
  }, [qrCodeUrl]);

  const handleRefreshQr = async () => {
    if (!user?.access_token || !id) return;
    await fetchQrCode(user.access_token, id);
  };


  const getStatusBadgeColor = (status: TicketStatus) => {
    switch (status) {
      case TicketStatus.PURCHASED:
        return "bg-success text-primary-foreground";
      case TicketStatus.CANCELLED:
        return "bg-destructive text-primary-foreground";
      default:
        return "bg-muted text-foreground";
    }
  };

  if (isTicketLoading) {
    return (
      <div className="bg-background min-h-screen text-foreground flex items-center justify-center">
        <div className="text-center">
          <div className="animate-spin rounded-full h-12 w-12 border-b-2 border-primary mx-auto mb-4"></div>
          <p>Loading ticket details...</p>
        </div>
      </div>
    );
  }

  if (error || !ticket) {
    return (
      <div className="bg-background min-h-screen text-foreground flex items-center justify-center p-4">
        <div className="text-center">
          <p className="text-destructive mb-4">{error || "Ticket not found"}</p>
          <Button 
            onClick={() => window.history.back()}
            variant="outline"
          >
            Go Back
          </Button>
        </div>
      </div>
    );
  }

  return (
    <div className="bg-background min-h-screen text-foreground flex items-center justify-center p-4">
      <div className="w-full max-w-md">
        <div className="relative bg-card text-card-foreground border rounded-xl p-6 sm:p-8">
          {/* Status Badge */}
          <div className="flex justify-center mb-6">
            <span
              className={`px-4 py-2 rounded-full text-sm font-medium ${getStatusBadgeColor(ticket.status)}`}
            >
              {ticket.status}
            </span>
          </div>

          {/* Event Information */}
          <div className="mb-6">
            <h1 className="font-heading text-3xl font-extrabold mb-2 text-center">{ticket.eventName}</h1>
            <div className="flex items-center justify-center gap-2 text-muted-foreground mb-4">
              <MapPin className="w-4" />
              <span>{ticket.eventVenue}</span>
            </div>
            <div className="flex items-center justify-center gap-2 text-muted-foreground">
              <Calendar className="w-4 text-muted-foreground" />
              <div className="text-center text-sm">
                {ticket.eventStart ? format(toIndiaClock(ticket.eventStart), "PPP 'at' p") : "Date TBD"}
                {ticket.eventEnd && (
                  <>
                    <br />
                    to {format(toIndiaClock(ticket.eventEnd), "PPP 'at' p")}
                  </>
                )}
              </div>
            </div>
          </div>

          {/* QR Code Section */}
          <div className="flex justify-center mb-8">
            <div className="bg-white p-4 rounded-2xl shadow-lg">
              <div className="w-32 h-32 flex items-center justify-center">
                {isQrLoading && (
                  <div className="text-center">
                    <div className="animate-spin rounded-full h-8 w-8 border-b-2 border-primary mx-auto mb-2"></div>
                    <div className="text-muted-foreground text-xs">Loading QR...</div>
                  </div>
                )}
                
                {qrError && (
                  <div className="text-center">
                    <div className="text-destructive text-xs mb-2">⚠️</div>
                    <div className="text-destructive text-xs mb-2">{qrError}</div>
                    <Button
                      size="sm"
                      onClick={handleRefreshQr}
                      className="text-xs"
                    >
                      <RefreshCw className="w-3 h-3 mr-1" />
                      Retry
                    </Button>
                  </div>
                )}
                
                {qrCodeUrl && !isQrLoading && !qrError && (
                  <img
                    src={qrCodeUrl}
                    alt="QR Code for ticket entry"
                    className="w-full h-full object-contain rounded-lg"
                  />
                )}
              </div>
            </div>
          </div>

          {/* QR Instructions */}
          <div className="text-center mb-8">
            <p className="text-muted-foreground text-sm">
              Present this QR code at the venue for entry
            </p>
            {qrCodeUrl && (
              <Button
                size="sm"
                onClick={handleRefreshQr}
                variant="outline" className="text-xs mt-2"
              >
                <RefreshCw className="w-3 h-3 mr-1" />
                Refresh QR Code
              </Button>
            )}
          </div>

          {/* Ticket Details */}
          <div className="space-y-4 mb-8">
            <div className="flex items-center gap-2">
              <Tag className="w-5 text-muted-foreground" />
              <div>
                <p className="font-semibold">Ticket Type</p>
                <p data-testid="ticket-type-name">{ticket.ticketTypeName}</p>
                <p className="text-muted-foreground text-sm">{ticket.description}</p>
              </div>
            </div>
            {/* lines up with the text of the row above, past its icon */}
            <div className="pl-7">
              <div>
                <p className="font-semibold">Price Paid</p>
                <p className="text-muted-foreground text-sm">₹{(ticket.pricePaid ?? ticket.price).toFixed(2)}</p>
              </div>
            </div>
          </div>

          {/* Ticket ID */}
          <div className="text-center border-t border-border pt-6">
            <h4 className="text-sm font-semibold font-mono text-muted-foreground">Ticket ID</h4>
            <p className="text-muted-foreground text-xs font-mono break-all mt-1">{ticket.id}</p>
          </div>

          {/* Actions */}
          <div className="flex justify-center mt-6">
            <Button
              onClick={() => window.history.back()}
            variant="outline"
            >
              Back to Tickets
            </Button>
          </div>
        </div>
      </div>
    </div>
  );
};

export default DashboardViewTicketPage;