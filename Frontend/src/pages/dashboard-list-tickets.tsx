import NavBar from "@/components/nav-bar";
import { SimplePagination } from "@/components/simple-pagination";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Card, CardContent, CardHeader } from "@/components/ui/card";
import { SpringBootPagination, TicketSummary } from "@/domain/domain";
import { listTickets } from "@/lib/api";
import { toIndiaClock } from "@/lib/time";
import { format } from "date-fns";
import { AlertCircle, IndianRupee, Tag, Ticket } from "lucide-react";
import { useEffect, useState } from "react";
import { useAuth } from "react-oidc-context";
import { Link } from "react-router";

const DashboardListTickets: React.FC = () => {
  const { isLoading, user } = useAuth();

  const [tickets, setTickets] = useState<
    SpringBootPagination<TicketSummary> | undefined
  >();
  const [error, setError] = useState<string | undefined>();
  const [page, setPage] = useState(0);
  const [size] = useState(8);
  const [sort] = useState<string | undefined>("createdAt,desc");
  const [isFetching, setIsFetching] = useState(false);

  useEffect(() => {
    if (isLoading || !user?.access_token) {
      return;
    }

    const doUseEffect = async () => {
      try {
        setIsFetching(true);
        setTickets(await listTickets(user.access_token, page, size, sort));
      } catch (err) {
        if (err instanceof Error) {
          setError(err.message);
        } else if (typeof err === "string") {
          setError(err);
        } else {
          setError("An unknown error occurred");
        }
      } finally {
        setIsFetching(false);
      }
    };

    doUseEffect();
  }, [isLoading, user?.access_token, page, size, sort]);

  if (error) {
    return (
      <div className="bg-black min-h-screen text-white">
        <NavBar />
        <Alert variant="destructive" className="bg-gray-900 border-red-700">
          <AlertCircle className="h-4 w-4" />
          <AlertTitle>Error</AlertTitle>
          <AlertDescription>{error}</AlertDescription>
        </Alert>
      </div>
    );
  }

  if (isFetching) {
    return (
      <div className="bg-black min-h-screen text-white flex items-center justify-center">
        <p>Loading...</p>
      </div>
    );
  }

  return (
    <div className="bg-black min-h-screen text-white">
      <NavBar />

      {/* Title */}
      <div className="py-8 px-4">
        <h1 className="text-2xl font-bold">Your Tickets</h1>
        <p>Tickets you have purchased</p>
      </div>

      <div className="max-w-lg mx-auto">
        {tickets?.content.map((ticketItem) => (
          <Link key={ticketItem.id} to={`/dashboard/tickets/${ticketItem.id}`}>
            <Card className="bg-gray-900 text-white">
              <CardHeader>
                <div className="flex justify-between">
                  <div className="flex items-center gap-2">
                    <Ticket className="h-5 w-5 text-gray-400" />
                    <h3 className="font-bold text-xl">
                      {ticketItem.eventName}
                    </h3>
                  </div>
                  <span>{ticketItem.status}</span>
                </div>
              </CardHeader>
              <CardContent className="space-y-4">
                <div className="text-sm">
                  <p className="font-medium">{ticketItem.ticketType.name}</p>
                  <p className="text-gray-400">
                    Event:{" "}
                    {ticketItem.eventStart
                      ? format(toIndiaClock(ticketItem.eventStart), "PP, p")
                      : "Date TBD"}
                  </p>
                  <p className="text-gray-400">
                    Bought: {format(toIndiaClock(ticketItem.createdAt), "PP, p")}
                  </p>
                </div>

                {/* Price */}
                <div className="flex items-center gap-2">
                  <IndianRupee className="h-5 w-5 text-gray-400" />
                  <p className="font-medium">{(ticketItem.pricePaid ?? ticketItem.ticketType.price).toFixed(2)}</p>
                </div>

                {/* Ticket ID */}
                <div className="flex items-center gap-2">
                  <Tag className="h-5 w-5 text-gray-400" />
                  <div>
                    <h4 className="font-medium">Ticket ID</h4>
                    <p className="text-gray-400 font-mono text-sm">
                      {ticketItem.id}
                    </p>
                  </div>
                </div>
              </CardContent>
            </Card>
          </Link>
        ))}
        {tickets && tickets.content.length === 0 && (
          <div className="text-center text-gray-400 py-10">No tickets yet.</div>
        )}
      </div>
      <div className="flex justify-center py-8">
        {tickets && tickets.content.length > 0 && (
          <SimplePagination pagination={tickets} onPageChange={setPage} />
        )}
      </div>
    </div>
  );
};

export default DashboardListTickets;
