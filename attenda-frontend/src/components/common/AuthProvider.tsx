"use client";
import { createContext, useCallback, useContext, useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import type { User } from "@/types/attendance";
import { api, ApiError, errorMessage } from "@/lib/api";
interface Session { sessionExpired: boolean; user: User | null; loading: boolean; error: string; refresh: () => Promise<User | null> }
const Context = createContext<Session | null>(null);
export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [sessionExpired, setSessionExpired] = useState(false);
  const sequence = useRef(0);
  const refresh = useCallback(() => {
    const current = ++sequence.current;
    return api<User>("/api/auth/me")
      .then(u => { if (current === sequence.current) { setSessionExpired(false); setUser(u); setError(""); } return u; })
      .catch(e => { if (current === sequence.current) { setUser(null); setError(e instanceof ApiError && e.status === 401 ? "" : errorMessage(e)); } return null; })
      .finally(() => { if (current === sequence.current) setLoading(false); });
  }, []);
  useEffect(() => {
    void refresh();
    const expired = () => { setSessionExpired(true); sequence.current++; setUser(null); setLoading(false); };
    window.addEventListener("attenda:unauthorized", expired);
    return () => window.removeEventListener("attenda:unauthorized", expired);
  }, [refresh]);
  return <Context.Provider value={{ sessionExpired, user, loading, error, refresh }}>{children}</Context.Provider>;
}
export function useAuth() { const ctx = useContext(Context); if (!ctx) throw new Error("AuthProvider is required"); return ctx; }
export function home(user: User) { return user.role === "STUDENT" ? "/student" : user.role === "TEACHER" ? "/teacher" : "/admin"; }
