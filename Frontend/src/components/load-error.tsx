import { AlertCircle } from "lucide-react";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";

const LoadError = ({ message, onRetry }: { message: string; onRetry: () => void }) => (
  <div className="max-w-lg mx-auto p-4 space-y-4">
    <Alert variant="destructive" className="bg-card border-destructive">
      <AlertCircle className="h-4 w-4" />
      <AlertTitle>Error</AlertTitle>
      <AlertDescription>{message}</AlertDescription>
    </Alert>
    <Button variant="outline" onClick={onRetry}>
      Try again
    </Button>
  </div>
);

export default LoadError;
