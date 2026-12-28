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
  const { signinRedirect, user } = useAuth();
  const token = user?.access_token ?? "";
  const isOnline = useSyncExternalStore(
    watchConnection,
    () => navigator.onLine,
  );
  // the token the server refused: once sign-in renews it, the notice goes
  const [refusedToken, setRefusedToken] = useState<string>();
  const [unreachable, setUnreachable] = useState(false);

  useEffect(() => {
    // the token that was refused, which may not be the current one any more
    const end = (event: Event) =>
      setRefusedToken((event as CustomEvent<string>).detail);
    window.addEventListener(SESSION_ENDED, end);
    return () => window.removeEventListener(SESSION_ENDED, end);
  }, []);

  const signInAgain = async () => {
    setUnreachable(false);
    // Ask first: a failed signinRedirect puts the whole app into loading, which empties the page
    try {
      const discovery = await fetch(
        `${import.meta.env.VITE_KEYCLOAK_AUTHORITY}/.well-known/openid-configuration`,
        { signal: AbortSignal.timeout(5000) },
      );
      if (!discovery.ok) throw new Error();
    } catch {
      setUnreachable(true);
      return;
    }
    // the callback page reads this and returns here
    localStorage.setItem(
      "redirectPath",
      window.location.pathname + window.location.search,
    );
    await signinRedirect();
  };

  return (
    <>
      {/* shortcut: with a pop-up open, keyboard and screen reader users must close it to reach this;
          make this its own dialog if that matters */}
      {/* over the page, not instead of it: what was being typed stays there to copy */}
      {refusedToken === token && (
        <div
          role="alert"
          data-session-notice
          className="pointer-events-auto sticky top-0 z-[60] flex flex-wrap items-center justify-center gap-3 border-b border-destructive bg-card p-3 text-center text-sm"
        >
          <p>Your session ended. Sign in again. Copy anything unsaved first.</p>
          <Button onClick={signInAgain}>Sign in again</Button>
          {unreachable && (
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
          className="sticky bottom-0 z-50 bg-foreground text-background text-center text-sm p-3"
        >
          You're offline. Some things won't work until the connection is back.
        </p>
      )}
    </>
  );
};

export default AppStatus;
