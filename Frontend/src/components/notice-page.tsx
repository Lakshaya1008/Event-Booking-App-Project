import { ReactNode } from "react";
import { Link } from "react-router";
import NavBar from "@/components/nav-bar";

/** A whole page that only says why there is nothing else to show. */
const NoticePage = ({ title, children }: { title: string; children: ReactNode }) => (
  <div className="min-h-screen bg-background text-foreground">
    <NavBar />
    <main className="max-w-lg mx-auto p-4 py-16 space-y-4 text-center">
      <h1 className="text-2xl font-bold">{title}</h1>
      <p>{children}</p>
      <Link to="/" className="inline-flex min-h-11 items-center underline">
        Go to the home page
      </Link>
    </main>
  </div>
);

export default NoticePage;
