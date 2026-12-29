import { ReactNode } from "react";
import { useAuth } from "react-oidc-context";
import { Navigate, useLocation } from "react-router";
import { useRoles } from "@/hooks/use-roles";
import { rememberPage } from "@/lib/remember-page";
import NoticePage from "@/components/notice-page";

interface ProtectedRouteProperties {
  children: ReactNode;
  allowedRoles?: ("ORGANIZER" | "ATTENDEE" | "STAFF")[];
}

const ProtectedRoute: React.FC<ProtectedRouteProperties> = ({ children, allowedRoles }) => {
  const { isLoading, isAuthenticated } = useAuth();
  const { isLoading: isRolesLoading, roles } = useRoles();
  const location = useLocation();

  if (isLoading || isRolesLoading) {
    return <p>Loading...</p>;
  }

  if (!isAuthenticated) {
    rememberPage();
    return <Navigate to="/login" state={{ from: location }} replace />;
  }

  if (allowedRoles && allowedRoles.length > 0) {
    const hasRole = allowedRoles.some((role) => roles.includes(role));
    if (!hasRole) {
      return <NoticePage title="Not allowed">Your account cannot open this page.</NoticePage>;
    }
  }

  return children;
};

export default ProtectedRoute;
