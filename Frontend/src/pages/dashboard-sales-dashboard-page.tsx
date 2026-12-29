import NavBar from "@/components/nav-bar";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { SalesDashboard } from "@/domain/domain";
import { getSalesDashboard } from "@/lib/api";
import { AlertCircle } from "lucide-react";
import { useEffect, useState } from "react";
import { useAuth } from "react-oidc-context";
import { useParams } from "react-router";

const DashboardSalesDashboardPage: React.FC = () => {
  const { isLoading, user } = useAuth();
  const { eventId } = useParams();

  const [data, setData] = useState<SalesDashboard | undefined>();
  const [error, setError] = useState<string | undefined>();

  useEffect(() => {
    const doFetch = async () => {
      if (!eventId || isLoading || !user?.access_token) {
        return;
      }
      try {
        setError(undefined);
        const res = await getSalesDashboard(user.access_token, eventId);
        setData(res);
      } catch (err) {
        if (err instanceof Error) setError(err.message);
        else if (typeof err === "string") setError(err);
        else setError("An unknown error occurred");
      }
    };
    doFetch();
  }, [eventId, isLoading, user?.access_token]);

  if (isLoading) {
    return <div className="min-h-screen bg-background text-foreground flex items-center justify-center">Loading...</div>;
  }

  return (
    <div className="min-h-screen bg-background text-foreground">
      <NavBar />
      <div className="container mx-auto px-4 py-8 max-w-3xl">
        <h1 className="text-2xl font-bold mb-6">Sales Dashboard</h1>

        {error && (
          <Alert variant="destructive" className="bg-card border-destructive mb-6">
            <AlertCircle className="h-4 w-4" />
            <AlertTitle>Error</AlertTitle>
            <AlertDescription>{error}</AlertDescription>
          </Alert>
        )}

        {data && (
          <div className="space-y-4">
            <Card className="bg-card border-border text-foreground">
              <CardHeader>
                <CardTitle>{data.eventName}</CardTitle>
              </CardHeader>
              <CardContent>
                <div className="grid grid-cols-2 gap-4">
                  <div className="bg-background p-4 rounded">
                    <p className="text-sm text-muted-foreground">Total Tickets Sold</p>
                    <p className="text-2xl font-bold">{data.totalTicketsSold}</p>
                  </div>
                  <div className="bg-background p-4 rounded">
                    <p className="text-sm text-muted-foreground">Total Revenue</p>
                    <p className="text-2xl font-bold">₹{data.totalRevenueFinal.toFixed(2)}</p>
                    {data.totalDiscountGiven > 0 && (
                      <p className="text-sm text-muted-foreground">
                        After ₹{data.totalDiscountGiven.toFixed(2)} in discounts
                      </p>
                    )}
                  </div>
                </div>
              </CardContent>
            </Card>

            <Card className="bg-card border-border text-foreground">
              <CardHeader>
                <CardTitle>By Ticket Type</CardTitle>
              </CardHeader>
              <CardContent className="space-y-2">
                {data.ticketTypeBreakdown.map((t) => (
                  <div key={t.ticketTypeName} className="bg-background p-4 rounded">
                    <div className="flex justify-between">
                      <p className="font-semibold">{t.ticketTypeName}</p>
                      <p className="text-sm text-muted-foreground">₹{t.basePrice.toFixed(2)}</p>
                    </div>
                    <div className="text-sm text-muted-foreground">Sold: {t.sold} / {t.totalAvailable ?? "Unlimited"} | Remaining: {t.remaining ?? "Unlimited"}</div>
                    <div className="text-sm text-muted-foreground">Revenue: ₹{t.revenueFinal.toFixed(2)}</div>
                  </div>
                ))}
              </CardContent>
            </Card>
          </div>
        )}
      </div>
    </div>
  );
};

export default DashboardSalesDashboardPage;


