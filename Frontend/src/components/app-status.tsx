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
  const { signinRedirect, error } = useAuth();
  const isOnline = useSyncExternalStore(
    watchConnection,
    () => navigator.onLine,
  );
  const [sessionEnded, setSessionEnded] = useState(false);
  const [triedSignIn, setTriedSignIn] = useState(false);

  useEffect(() => {
    const end = () => setSessionEnded(true);
    window.addEventListener(SESSION_ENDED, end);
    return () => window.removeEventListener(SESSION_ENDED, end);
  }, []);

  const signInAgain = () => {
    // the callback page reads this and returns here
    localStorage.setItem(
      "redirectPath",
      window.location.pathname + window.location.search,
    );
    setTriedSignIn(true);
    signinRedirect(); // a failure lands in `error`, it does not throw
  };

  return (
    <>
      {/* over the page, not instead of it: what was being typed stays there to copy */}
      {sessionEnded && (
        <div
          role="alert"
          className="sticky top-0 z-50 flex flex-wrap items-center justify-center gap-3 border-b border-destructive bg-card p-3 text-center text-sm"
        >
          <p>Your session ended. Sign in again. Copy anything unsaved first.</p>
          <Button onClick={signInAgain}>Sign in again</Button>
          {triedSignIn && error && (
            <p className="w-full text-destructive">
              Couldn't reach sign-in. Try again in a few minutes.
            </p>
          )}
        </div>
      )}
      {children}
      {!isOnline && (
        <p
          role="status"
          className="fixed inset-x-0 bottom-0 z-50 bg-foreground text-background text-center text-sm p-3"
        >
          You're offline. Some things won't work until the connection is back.
        </p>
      )}
    </>
  );
};

export default AppStatus;
