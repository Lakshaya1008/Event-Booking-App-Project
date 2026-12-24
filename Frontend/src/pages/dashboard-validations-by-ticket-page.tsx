import NavBar from "@/components/nav-bar";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { TicketValidationResponse } from "@/domain/domain";
import { getTicketValidations } from "@/lib/api";
import { AlertCircle, ScanLine } from "lucide-react";
import { useEffect, useState } from "react";
import { useAuth } from "react-oidc-context";
import { useParams } from "react-router";

const DashboardValidationsByTicketPage: React.FC = () => {
  const { isLoading, user } = useAuth();
  const { ticketId } = useParams();

  const [data, setData] = useState<TicketValidationResponse[] | undefined>();
  const [error, setError] = useState<string | undefined>();

  useEffect(() => {
    const doFetch = async () => {
      if (!ticketId || isLoading || !user?.access_token) return;
      try {
        setError(undefined);
        const res = await getTicketValidations(user.access_token, ticketId);
        setData(res);
      } catch (err) {
        if (err instanceof Error) setError(err.message);
        else if (typeof err === "string") setError(err);
        else setError("An unknown error occurred");
      }
    };
    doFetch();
  }, [ticketId, isLoading, user?.access_token]);

  return (
    <div className="min-h-screen bg-background text-foreground">
      <NavBar />
      <div className="container mx-auto px-4 py-8 max-w-3xl">
        <h1 className="text-2xl font-bold mb-6">Ticket Validations</h1>

        {error && (
          <Alert variant="destructive" className="bg-card border-destructive mb-6">
            <AlertCircle className="h-4 w-4" />
            <AlertTitle>Error</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        )}

        <div className="space-y-2">
          {data?.map((v, idx) => (
            <Card key={`${v.ticketId}-${idx}`} className="bg-card border-border">
              <CardHeader>
                <div className="flex justify-between items-center">
                  <CardTitle className="text-base flex items-center gap-2">
                    <ScanLine className="h-4 w-4 text-muted-foreground" />
                    Ticket {v.ticketId}
                  </CardTitle>
                  <span className="text-sm">{v.status}</span>
                </div>
              </CardHeader>
              <CardContent>
                <p className="text-muted-foreground text-sm">Validation recorded.</p>
              </CardContent>
            </Card>
          ))}
        </div>
      </div>
    </div>
  );
};

export default DashboardValidationsByTicketPage;


