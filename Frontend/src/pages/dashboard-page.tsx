import { useRoles } from "@/hooks/use-roles";
import { Navigate } from "react-router";

const DashboardPage: React.FC = () => {
  const { isLoading, isOrganizer, isStaff } = useRoles();

  if (isLoading) {
    return <p>Loading...</p>;
  }

  // <Navigate> redirects even on the first draw; calling navigate() there is ignored
  const home = isOrganizer ? "/dashboard/events" : isStaff ? "/dashboard/validate-qr" : "/dashboard/tickets";
  return <Navigate to={home} replace />;
};

export default DashboardPage;
