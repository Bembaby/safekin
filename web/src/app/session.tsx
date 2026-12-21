import { createContext, useContext } from "react";
import type { FamilyApi } from "../core/api/client";
import type { Account } from "../core/api/schema";
type Session = {
  user: Account;
  api: FamilyApi;
  end: (logout: boolean) => void;
  recheck: () => void;
};
export const SessionContext = createContext<Session | null>(null);
export function useSession() {
  const current = useContext(SessionContext);
  if (!current) throw Error("No active session.");
  return current;
}
