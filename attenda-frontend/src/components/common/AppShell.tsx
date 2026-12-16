"use client";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import type { ReactNode } from "react";
import type { Role } from "@/types/attendance";
import { api, errorMessage } from "@/lib/api";
import { home, useAuth } from "./AuthProvider";
import { PasswordDialog } from "./PasswordOptions";
import StudentShell from "@/components/student/StudentShell";
export default function AppShell({ roles, children }: { roles: Role[]; children: ReactNode }) {
  const { user, loading, error, refresh } = useAuth();
  const router = useRouter(), path = usePathname();
  const [busy, setBusy] = useState(false), [logoutError, setLogoutError] = useState("");
  // 担任に設定されている教員だけに「担任クラス」を出す（管理者は全クラスを見られる）。
  const [homeroom, setHomeroom] = useState(false);
  const staffRole = user?.role === "TEACHER" ? "TEACHER" : user?.role === "ADMIN" ? "ADMIN" : "";
  useEffect(() => {
    if (!staffRole || user?.passwordChangeRequired) { setHomeroom(false); return; }
    if (staffRole === "ADMIN") { setHomeroom(true); return; }
    const c = new AbortController();
    api<{ classes: unknown[] }>("/api/teacher/homeroom", { signal: c.signal }).then(r => setHomeroom(r.classes.length > 0)).catch(() => { if (!c.signal.aborted) setHomeroom(false); });
    return () => c.abort();
  }, [staffRole, user?.userId, user?.passwordChangeRequired]);
  useEffect(() => { if (!loading && !user && !error) router.replace("/login"); }, [loading, user, error, router]);
  if (loading) return <main className="centered" aria-busy="true">ログイン状態を確認しています…</main>;
  if (error) return <main className="centered"><p role="alert">{error}</p><button onClick={() => void refresh()}>接続を再確認</button></main>;
  if (!user) return null;
  if (user.passwordChangeRequired) return <PasswordDialog required />;
  if (!roles.includes(user.role)) return <main className="centered"><h1>この画面は利用できません</h1><Link href={home(user)}>自分のホームへ</Link></main>;
  const links = user.role === "TEACHER" ? [["/teacher", "担当授業"], ["/teacher/history", "出席履歴・集計"]]
    : [["/admin", "管理ホーム"], ["/admin/monthly", "月間時間割"]];
  if (homeroom) links.push(["/teacher/homeroom", user.role === "TEACHER" ? "担任クラス" : "クラス別出席"]);
  links.push(["/settings", "設定"]);
  function isCurrent(href: string) {
    if (href === "/teacher") return path === href || path.startsWith("/teacher/lessons/");
    if (href === "/teacher/homeroom") return path.startsWith(href);
    if (href === "/admin") return path === href || (path.startsWith("/admin/") && path !== "/admin/monthly");
    return path === href;
  }
  async function logout() {
    setBusy(true); setLogoutError("");
    try { await api<void>("/api/auth/logout", { method: "POST" }); await refresh(); router.replace("/login"); }
    catch (e) { setLogoutError(errorMessage(e)); } finally { setBusy(false); }
  }
  if (user.role === "STUDENT") {
    return <StudentShell path={path} busy={busy} error={logoutError} onLogout={() => void logout()}>{children}</StudentShell>;
  }
  const portal = user.role === "TEACHER" ? "教員ポータル" : "管理者ポータル";
  return <div className="app-layout">
    <aside className="sidebar">
      <Link className="brand" href={home(user)}>Attenda</Link>
      <nav aria-label="メインメニュー">
        {links.map(([href, label]) => <Link key={href} href={href}
          aria-current={isCurrent(href) ? path === href ? "page" : "location" : undefined}>{label}</Link>)}
      </nav>
    </aside>
    <div className="staff-body">
      <header className="staff-header">
        <span className="staff-portal">{portal}</span>
        <div className="staff-account">
          <span>{user.displayName}</span>
          <button className="secondary compact" onClick={() => void logout()} disabled={busy}>ログアウト</button>
        </div>
      </header>
      <main className="workspace">
        {logoutError && <p className="error" role="alert">{logoutError}</p>}
        {children}
      </main>
    </div>
  </div>;
}
