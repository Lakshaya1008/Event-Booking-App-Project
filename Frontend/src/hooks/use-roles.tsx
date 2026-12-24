import { useAuth } from "react-oidc-context";
import { jwtDecode } from "jwt-decode";

interface UseRolesReturn {
  isLoading: boolean;
  roles: string[];
  isOrganizer: boolean;
  isAttendee: boolean;
  isStaff: boolean;
}

interface JwtPayload {
  realm_access?: {
    roles?: string[];
  };
}

// Read straight from the token on each render: no copy in state that can lag behind it.
function rolesFrom(accessToken: string | undefined): string[] {
  if (!accessToken) {
    return [];
  }
  try {
    const roles = jwtDecode<JwtPayload>(accessToken).realm_access?.roles || [];
    // Normalize roles to support both KEYCLOAK styles: ["ORGANIZER"] and ["ROLE_ORGANIZER"]
    return roles.map((r) => r.replace(/^ROLE_/, ""));
  } catch (error) {
    console.error("Error parsing JWT: " + error);
    return [];
  }
}

export const useRoles = (): UseRolesReturn => {
  const { isLoading, user } = useAuth();
  const roles = rolesFrom(isLoading ? undefined : user?.access_token);

  return {
    isLoading,
    roles,
    isOrganizer: roles.includes("ORGANIZER"),
    isAttendee: roles.includes("ATTENDEE"),
    isStaff: roles.includes("STAFF"),
  };
};
