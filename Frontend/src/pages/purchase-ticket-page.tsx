import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { purchaseTicket } from "@/lib/api";
import { CheckCircle, CreditCard, Plus, Minus } from "lucide-react";
import { useEffect, useState } from "react";
import { useAuth } from "react-oidc-context";
import { useNavigate, useParams } from "react-router";

const PurchaseTicketPage: React.FC = () => {
  const { eventId, ticketTypeId } = useParams();
  const { isLoading, user } = useAuth();
  const navigate = useNavigate();
  const [error, setError] = useState<string | undefined>();
  const [isPurchaseSuccess, setIsPurchaseASuccess] = useState(false);
  const [quantity, setQuantity] = useState(1);
  const [isProcessing, setIsProcessing] = useState(false);
  const [purchasedTickets, setPurchasedTickets] = useState<number>(0);
  const [quantityHint, setQuantityHint] = useState<string | undefined>();

  useEffect(() => {
    if (!isPurchaseSuccess) {
      return;
    }
    const timer = setTimeout(() => {
      navigate("/");
    }, 3000);

    return () => clearTimeout(timer);
  }, [isPurchaseSuccess, navigate]);

  const handleQuantityChange = (change: number) => {
    const newQuantity = quantity + change;
    if (newQuantity >= 1 && newQuantity <= 10) {
      setQuantity(newQuantity);
      setQuantityHint(undefined);
    } else if (newQuantity < 1) {
      setQuantityHint("Minimum 1 ticket");
    } else if (newQuantity > 10) {
      setQuantityHint("Maximum 10 tickets per purchase");
    }
  };

  const handlePurchase = async () => {
    if (isLoading || !user?.access_token || !eventId || !ticketTypeId) {
      return;
    }
    
    try {
      setIsProcessing(true);
      setError(undefined);
      
      // FIXED: Using new API that accepts quantity and returns ticket array
      const tickets = await purchaseTicket(
        user.access_token, 
        eventId, 
        ticketTypeId, 
        quantity
      );
      
      setPurchasedTickets(tickets.length);
      setIsPurchaseASuccess(true);
    } catch (err) {
      if (err instanceof Error) {
        setError(err.message);
      } else if (typeof err === "string") {
        setError(err);
      } else {
        setError("An unknown error occurred");
      }
    } finally {
      setIsProcessing(false);
    }
  };

  if (isPurchaseSuccess) {
    return (
      <div className="bg-background min-h-screen text-foreground flex items-center">
        <div className="max-w-md mx-auto p-8 text-center">
          <div className="bg-card p-8 rounded-lg border border-border shadow-sm text-foreground">
            <div className="space-y-4">
              <CheckCircle className="h-16 w-16 text-success mx-auto" />
              <h2 className="text-2xl font-bold text-success">Thank you!</h2>
              <p className="text-muted-foreground">
                Your ticket purchase was successful.
              </p>
              <div className="bg-accent p-4 rounded-lg">
                <p className="text-success font-semibold">
                  {purchasedTickets} ticket{purchasedTickets > 1 ? 's' : ''} purchased
                </p>
                <p className="text-success text-sm mt-1">
                  Check your dashboard to view your tickets and QR codes
                </p>
              </div>
              <p className="text-muted-foreground text-sm">
                Redirecting to home page in a few seconds...
              </p>
            </div>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="bg-background min-h-screen text-foreground">
      <div className="max-w-md mx-auto py-20">
        <div className="bg-card border-border shadow-sm border rounded-lg space-y-6 p-6">
          <h2 className="text-2xl font-bold text-muted-foreground text-center">
            Purchase Tickets
          </h2>

          {error && (
            <div className="border border-destructive rounded-lg p-4 bg-card">
              <div className="text-destructive text-sm">
                <strong>Error:</strong> {error}
              </div>
            </div>
          )}

          {/* Quantity Selection */}
          <div className="space-y-2">
            <Label className="text-muted-foreground">Number of Tickets</Label>
            <div className="flex items-center justify-center space-x-4">
              <Button
                type="button"
                onClick={() => handleQuantityChange(-1)}
                disabled={quantity <= 1}
                variant="outline" className="w-11 p-0"
              >
                <Minus className="h-4 w-4" />
              </Button>
              <div className="text-2xl font-bold text-muted-foreground w-12 text-center">
                {quantity}
              </div>
              <Button
                type="button"
                onClick={() => handleQuantityChange(1)}
                disabled={quantity >= 10}
                variant="outline" className="w-11 p-0"
              >
                <Plus className="h-4 w-4" />
              </Button>
            </div>
            <p className="text-xs text-muted-foreground text-center">
              Maximum 10 tickets per purchase
            </p>
            {quantityHint && (
              <p className="text-xs text-destructive text-center">{quantityHint}</p>
            )}
          </div>

          {/* Mock Payment Form */}
          <div className="space-y-4 border-t pt-4">
            <h3 className="text-lg font-semibold text-muted-foreground">Payment Information</h3>
            
            {/* Credit Card Number */}
            <div className="space-y-2">
              <Label className="text-muted-foreground">Credit Card Number</Label>
              <div className="relative">
                <Input
                  type="text"
                  placeholder="1234 5678 9012 3456"
                  maxLength={19}
                  className="pl-10"
                />
                <CreditCard className="absolute h-4 w-4 text-muted-foreground top-2.5 left-3" />
              </div>
            </div>

            <div className="space-y-2">
              <Label className="text-muted-foreground">Cardholder Name</Label>
              <div className="relative">
                <Input
                  type="text"
                  placeholder="John Smith"
                  className="pl-10"
                />
                <CreditCard className="absolute h-4 w-4 text-muted-foreground top-2.5 left-3" />
              </div>
            </div>
          </div>

          <div className="flex justify-center pt-4">
            <Button
              className="cursor-pointer w-full py-3 text-lg"
              onClick={handlePurchase}
              disabled={isProcessing}
            >
              {isProcessing 
                ? "Processing..." 
                : `Purchase ${quantity} Ticket${quantity > 1 ? 's' : ''}`
              }
            </Button>
          </div>

          <div className="text-muted-foreground text-xs flex items-center justify-center border-t pt-4">
            This is a mock page, no payment details should be entered.
          </div>
        </div>
      </div>
    </div>
  );
};

export default PurchaseTicketPage;