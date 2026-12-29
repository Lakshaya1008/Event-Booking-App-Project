import { useAuth } from "react-oidc-context";
import { Avatar, AvatarFallback } from "./ui/avatar";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "./ui/dropdown-menu";
import { LogOut } from "lucide-react";
import { useRoles } from "@/hooks/use-roles";
import { Link, useLocation, useNavigate } from "react-router";
import { Button } from "./ui/button";
import { rememberPage } from "@/lib/remember-page";

const NavBar: React.FC = () => {
  const { isAuthenticated, user, signinRedirect, signoutRedirect } = useAuth();
  const { isOrganizer } = useRoles();
  const navigate = useNavigate();
  const inDashboard = useLocation().pathname.startsWith("/dashboard");
  const signIn = () => {
    rememberPage();
    signinRedirect();
  };

  return (
    <div className="bg-background border-b border-border text-foreground">
      <div className="container mx-auto p-4">
        <div className="flex justify-between items-center gap-2">
          <div className="flex gap-6 md:gap-20 items-center">
            <Link to="/" className="inline-flex min-h-11 items-center text-xl font-bold">
              Calvori
            </Link>
            {isAuthenticated && inDashboard && (
              <nav className="text-muted-foreground flex gap-4 md:gap-8">
                {isOrganizer && (
                  <Link to="/dashboard/events" className="inline-flex min-h-11 min-w-11 items-center">
                    Events
                  </Link>
                )}
                <Link to="/dashboard/tickets" className="inline-flex min-h-11 min-w-11 items-center">
                  Tickets
                </Link>
              </nav>
            )}
          </div>

          {!isAuthenticated ? (
            <Button onClick={signIn}>Log in</Button>
          ) : (
          <div className="flex gap-4 items-center">
          {!inDashboard && <Button onClick={() => navigate("/dashboard")}>Dashboard</Button>}
          <DropdownMenu>
            <DropdownMenuTrigger aria-label="Account" className="flex size-11 items-center justify-center">
              <Avatar className="h-8 w-8">
                <AvatarFallback className="bg-muted">
                  {user?.profile?.preferred_username?.slice(0, 2).toUpperCase()}
                </AvatarFallback>
              </Avatar>
            </DropdownMenuTrigger>
            <DropdownMenuContent
              className="w-56 bg-card border-border text-foreground"
              align="end"
            >
              <DropdownMenuLabel className="font-normal">
                <p className="text-sm font-medium">
                  {user?.profile?.preferred_username}
                </p>
                <p className="text-sm text-muted-foreground">{user?.profile?.email}</p>
              </DropdownMenuLabel>
              <DropdownMenuSeparator />
              <DropdownMenuItem
                className="min-h-11"
                onClick={() => signoutRedirect()}
              >
                <LogOut />
                <span>Log Out</span>
              </DropdownMenuItem>
            </DropdownMenuContent>
          </DropdownMenu>
          </div>
          )}
        </div>
      </div>
    </div>
  );
};

export default NavBar;
