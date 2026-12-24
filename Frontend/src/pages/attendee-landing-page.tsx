import { useAuth } from "react-oidc-context";
import { Button } from "../components/ui/button";
import { useNavigate } from "react-router";
import { Input } from "@/components/ui/input";
import { AlertCircle, Search } from "lucide-react";
import { useEffect, useState, useCallback } from "react";
import { PublishedEventSummary, SpringBootPagination } from "@/domain/domain";
import { listPublishedEvents, searchPublishedEvents } from "@/lib/api";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import PublishedEventCard from "@/components/published-event-card";
import { SimplePagination } from "@/components/simple-pagination";

const AttendeeLandingPage: React.FC = () => {
  const { isAuthenticated, isLoading, signinRedirect, signoutRedirect, user } =
    useAuth();

  // Auto-redirect to login if not authenticated and not loading
  useEffect(() => {
    if (!isLoading && !isAuthenticated) {
      signinRedirect();
    }
  }, [isLoading, isAuthenticated, signinRedirect]);

  const navigate = useNavigate();

  const [page, setPage] = useState(0);
  const [publishedEvents, setPublishedEvents] = useState<
    SpringBootPagination<PublishedEventSummary> | undefined
  >();
  const [error, setError] = useState<string | undefined>();
  const [query, setQuery] = useState<string>("");
  const [size] = useState(8);
  const [sort] = useState<string | undefined>("start,asc");
  const [isFetching, setIsFetching] = useState(false);
  // What is searched for. It follows the search box after a short pause in typing.
  const [search, setSearch] = useState({ term: "" });

  const startSearch = useCallback((term: string) => {
    setPage(0);
    setSearch({ term });
  }, []);

  useEffect(() => {
    const term = query.trim();
    if (term === search.term) {
      return;
    }
    const timer = setTimeout(() => startSearch(term), 300);
    return () => clearTimeout(timer);
  }, [query, search.term, startSearch]);

  const accessToken = user?.access_token;

  useEffect(() => {
    if (isLoading || !accessToken) {
      return;
    }
    // Set when a newer request replaces this one, so a late answer is ignored.
    let outdated = false;

    const load = async () => {
      setError(undefined);
      setIsFetching(true);
      try {
        const events = search.term
          ? await searchPublishedEvents(accessToken, search.term, page, size, sort)
          : await listPublishedEvents(accessToken, page, size, sort);
        if (!outdated) {
          setPublishedEvents(events);
        }
      } catch (err) {
        if (!outdated) {
          setPublishedEvents(undefined);
          setError(err instanceof Error ? err.message : "An unknown error has occurred");
        }
      } finally {
        if (!outdated) {
          setIsFetching(false);
        }
      }
    };
    load();

    return () => {
      outdated = true;
    };
  }, [isLoading, accessToken, search, page, size, sort]);

  if (isLoading) {
    return <p>Loading...</p>;
  }

  return (
    <div className="bg-background min-h-screen text-foreground">
      {/* Nav */}
      <div className="flex justify-end p-4 container mx-auto">
        {isAuthenticated ? (
          <div className="flex gap-4">
            <Button
              onClick={() => navigate("/dashboard")}
              className="cursor-pointer"
            >
              Dashboard
            </Button>
            <Button
              className="cursor-pointer"
              onClick={() => signoutRedirect()}
            >
              Log out
            </Button>
          </div>
        ) : (
          <div className="flex gap-4">
            <Button className="cursor-pointer" onClick={() => signinRedirect()}>
              Log in
            </Button>
          </div>
        )}
      </div>
      {/* Hero */}
      <div className="container mx-auto px-4 mb-8">
        <div className="on-navy bg-primary text-primary-foreground rounded-lg">
          <div className="min-h-[200px] md:min-h-[250px] p-6 md:p-20">
            <h1 className="font-heading text-3xl font-extrabold mb-4">
              Find Tickets to Your Next Event
            </h1>
            <div className="flex gap-2 max-w-lg">
              <Input
                className="bg-card text-foreground"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
              />
              <Button variant="secondary" aria-label="Search" onClick={() => startSearch(query.trim())}>
                <Search />
              </Button>
            </div>
          </div>
        </div>
      </div>

      {error && (
        <div className="px-4 pb-4">
          <Alert variant="destructive" className="bg-card border-destructive">
            <AlertCircle className="h-4 w-4" />
            <AlertTitle>Error</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        </div>
      )}

      {isFetching && !publishedEvents && (
        <div className="text-center text-muted-foreground py-10">Loading...</div>
      )}

      {/* Published Event Cards */}
      <div className="grid grid-cols-2 gap-4 px-4 md:grid-cols-4">
        {publishedEvents?.content?.map((publishedEvent) => (
          <PublishedEventCard
            publishedEvent={publishedEvent}
            key={publishedEvent.id}
          />
        ))}
      </div>
      {publishedEvents && publishedEvents.content.length === 0 && (
        <div className="text-center text-muted-foreground py-10">No events found.</div>
      )}

      {publishedEvents && publishedEvents.content.length > 0 && (
        <div className="w-full flex justify-center py-8">
          <SimplePagination
            pagination={publishedEvents}
            onPageChange={setPage}
          />{" "}
        </div>
      )}
    </div>
  );
};

export default AttendeeLandingPage;
