import { ReactNode, useEffect, useState, useSyncExternalStore } from "react";
import { useAuth } from "react-oidc-context";
import { Button } from "@/components/ui/button";
import { SESSION_ENDED } from "@/lib/api";

const watchConnection = (onChange: () => void) => {
  window.addEventListener("online", onChange);
  window.addEventListener("offline", onChange);
  return () => {
    window.removeEventListener("online", onChange);
    window.removeEventListener("offline", onChange);
  };
};

/** The two states every page shares: no connection, and a session the server no longer accepts. */
const AppStatus = ({ children }: { children: ReactNode }) => {
  const { signinRedirect } = useAuth();
  const isOnline = useSyncExternalStore(watchConnection, () => navigator.onLine);
  const [sessionEnded, setSessionEnded] = useState(false);

  useEffect(() => {
    const end = () => setSessionEnded(true);
    window.addEventListener(SESSION_ENDED, end);
    return () => window.removeEventListener(SESSION_ENDED, end);
  }, []);

  const signInAgain = () => {
    // the callback page reads this and returns here
    localStorage.setItem("redirectPath", window.location.pathname + window.location.search);
    signinRedirect();
  };

  return (
    <>
      {sessionEnded ? (
        <div role="alert" className="min-h-screen flex flex-col items-center justify-center gap-4 p-4 text-center">
          <p className="text-lg">Your session ended. Sign in again.</p>
          <Button onClick={signInAgain}>Sign in again</Button>
        </div>
      ) : (
        children
      )}
      {!isOnline && (
        <p role="status" className="fixed inset-x-0 bottom-0 z-50 bg-foreground text-background text-center text-sm p-3">
          You're offline. Some things won't work until the connection is back.
        </p>
      )}
    </>
  );
};

export default AppStatus;
