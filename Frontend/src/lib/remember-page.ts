/** The callback page reads this after sign-in and returns here. */
export const rememberPage = () =>
  localStorage.setItem(
    "redirectPath",
    globalThis.location.pathname + globalThis.location.search,
  );
