"use client";
import "./staff.css";
import "../teacher/portal.css";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { createContext, useEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import type { Role } from "@/types/attendance";
import { api, errorMessage } from "@/lib/api";
import { home, useAuth } from "./AuthProvider";
import { PasswordDialog } from "./PasswordOptions";
import { StudentPreferences } from "@/components/student/StudentPreferences";
import StudentShell from "@/components/student/StudentShell";
export const TeacherLogout = createContext<ReactNode>(null);
export default function AppShell({ roles, children }: { roles: Role[]; children: ReactNode }) {
  const { user, loading, error, refresh } = useAuth();
  const router = useRouter(), path = usePathname();
  const [busy, setBusy] = useState(false), [logoutError, setLogoutError] = useState("");
  // 担任に設定されている教員だけに「担任クラス」を出す（管理者は全クラスを見られる）。
  // 担任のクラスがあると分かった教員のユーザーID（別のユーザーに切り替わったら使わない）。
  const [homeroomUser, setHomeroomUser] = useState<string | null>(null);
  const teacherUserId = user?.role === "TEACHER" && !user.passwordChangeRequired ? String(user.userId) : "";
  useEffect(() => {
    if (!teacherUserId) return;
    const c = new AbortController();
    api<{ classes: unknown[] }>("/api/teacher/homeroom", { signal: c.signal })
      .then(r => setHomeroomUser(r.classes.length > 0 ? teacherUserId : null))
      .catch(() => { if (!c.signal.aborted) setHomeroomUser(null); });
    return () => c.abort();
  }, [teacherUserId]);
  const homeroom = user?.role === "ADMIN" || (!!teacherUserId && homeroomUser === teacherUserId);
  useEffect(() => { if (!loading && !user && !error) router.replace("/login"); }, [loading, user, error, router]);
  if (loading) return <main className="centered" aria-busy="true">ログイン状態を確認しています…</main>;
  if (error) return <main className="centered"><p role="alert">{error}</p><button onClick={() => void refresh()}>接続を再確認</button></main>;
  if (!user) return null;
  if (user.passwordChangeRequired) return <PasswordDialog required />;
  if (!roles.includes(user.role)) return <main className="centered"><h1>この画面は利用できません</h1><Link href={home(user)}>自分のホームへ</Link></main>;
  const teacher = user.role === "TEACHER";
  const links = teacher ? [
    ["/teacher", "担当授業", "calendar"], ["/teacher/history", "出席履歴・集計","chart"],
  ] : [
    ["/admin","管理ホーム","grid"],["/admin/monthly","月間時間割","calendar"],
    ["/admin/lessons","授業日程","clock"],["/admin/calendar-events","行事・休暇","flag"],
    ["/admin/courses","授業編成","book"],["/admin/course-students","履修者","users"],
    ["/admin/seats","座席配置","grid"],["/admin/subjects","科目","list"],
    ["/admin/students","学生","user"],["/admin/teachers","教員","users"],
    ["/admin/classes","クラス","book"],["/admin/class-memberships","所属・出席番号","list"],
  ];
  if (homeroom) links.push(["/teacher/homeroom", teacher ? "担任クラス" : "クラス別出席", "users"]);
  links.push(["/notices","お知らせ","bell"], ["/settings", "設定","settings"]);
  const headings:Record<string,string> = {"/admin/monthly":"スケジュール","/admin/courses":"授業管理","/admin/students":"名簿管理","/notices":"共通"};
  function isCurrent(href: string) {
    if (href === "/teacher") return path === href || path.startsWith("/teacher/lessons/");
    if (href === "/teacher/homeroom") return path.startsWith(href);
    return path === href;
  }
  async function logout() {
    setBusy(true); setLogoutError("");
    try { await api<void>("/api/auth/logout", { method: "POST" }); await refresh(); router.replace("/login"); }
    catch (e) { setLogoutError(errorMessage(e)); } finally { setBusy(false); }
  }
  if (user.role === "STUDENT") {
    return <StudentPreferences key={user.userId} userId={user.userId}>
      <StudentShell path={path} busy={busy} error={logoutError} onLogout={() => void logout()}>{children}</StudentShell>
    </StudentPreferences>;
  }
  const logoutButton = <button className="secondary compact" onClick={() => void logout()} disabled={busy}><StaffIcon name="logout"/>ログアウト</button>;
  const inSettings = teacher && path === "/settings";
  const navigation = (
      <nav aria-label="メインメニュー">
        {links.map(([href, label, icon]) => <div key={href}>
          {!teacher && headings[href] && <small>{headings[href]}</small>}
          <Link href={href} title={teacher ? label : undefined} aria-label={teacher ? label : undefined}
          aria-current={isCurrent(href) ? path === href ? "page" : "location" : undefined}><StaffIcon name={icon} />{teacher ? <span>{label}</span> : label}</Link></div>)}
      </nav>
  );
  const account = <StaffAccount name={user.displayName} logout={logoutButton} />;
  return <div className="app-layout" data-staff={teacher ? "teacher" : "admin"}>
    {teacher ? <TeacherSidebar account={account}>{navigation}</TeacherSidebar> :
      <aside className="sidebar">
        <Link className="brand" href={home(user)}>Attenda</Link>
        {navigation}
        {account}
      </aside>}
    <div className="staff-body">
      <main className="workspace">
        {logoutError && <p className="error" role="alert">{logoutError}</p>}
        {inSettings ? <TeacherLogout.Provider value={logoutButton}>{children}</TeacherLogout.Provider> : children}
      </main>
    </div>
  </div>;
}

function StaffAccount({name,logout}:{name:string;logout:ReactNode}) {
  const root=useRef<HTMLDivElement>(null);
  const toggle=useRef<HTMLButtonElement>(null);
  const [open,setOpen]=useState(false);
  useEffect(()=>{
    if(!open) return;
    function dismiss(event:PointerEvent) {
      if(event.target instanceof Node && !root.current?.contains(event.target)) setOpen(false);
    }
    document.addEventListener("pointerdown",dismiss);
    return ()=>document.removeEventListener("pointerdown",dismiss);
  },[open]);
  return <div className="staff-account" ref={root}
    onBlur={e=>{if(!e.currentTarget.contains(e.relatedTarget))setOpen(false);}}
    onKeyDown={e=>{
      if(open && e.key==="Escape"){
        e.preventDefault();
        setOpen(false);
        toggle.current?.focus();
      }
    }}>
    <button className="account-toggle" ref={toggle} type="button" aria-label={name+" のアカウント"}
      aria-expanded={open} onClick={()=>setOpen(!open)}>
      <span className="staff-avatar" aria-hidden>{name.slice(0,1)}</span>
      <span>{name}</span><StaffIcon name="expand"/>
    </button>
    {open && <div className="account-options">
      <Link href="/settings" onClick={()=>setOpen(false)}><StaffIcon name="settings"/>アカウント設定</Link>
      {logout}
    </div>}
  </div>;
}

function TeacherSidebar({account,children}:{account:ReactNode; children:ReactNode}) {
  const drawer=useRef<HTMLDialogElement>(null);
  const [compact,setCompact]=useState(false);
  const brand=<Link className="brand" href="/teacher">Attenda</Link>;
  const content=<>
    <div className="faculty-caption">教員ポータル</div>
    {children}
    {account}
  </>;
  return <>
    <aside className="sidebar faculty-rail" data-compact={compact}>
      <div className="faculty-brand">
        {brand}
        <button className="rail-toggle" aria-label={compact?"メニューを広げる":"メニューを折りたたむ"}
          aria-expanded={!compact} onClick={()=>setCompact(!compact)}><StaffIcon name="panel"/></button>
        <button className="drawer-toggle" aria-label="メニューを開く" onClick={()=>drawer.current?.showModal()}><StaffIcon name="menu"/></button>
      </div>
      {content}
    </aside>
    <dialog className="faculty-drawer" aria-label="教員メニュー" ref={drawer}
      onClick={e=>{if(e.target===e.currentTarget || (e.target instanceof Element && e.target.closest("a")))drawer.current?.close();}}>
      <div className="sidebar">
        <div className="faculty-brand">{brand}<button aria-label="メニューを閉じる" onClick={()=>drawer.current?.close()}><StaffIcon name="close"/></button></div>
        {content}
      </div>
    </dialog>
  </>;
}

const paths:Record<string,string> = {
  expand:"M7 10l5-5 5 5M7 14l5 5 5-5",
  logout:"M10 4H5a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h5M10 12h11m-5-5 5 5-5 5",
  panel:"M3 4h18v16H3zM10 4v16", menu:"M3 6h18M3 12h18M3 18h18", close:"M5 5l14 14M5 19 19 5",
  calendar:"M4 5h16v16H4zM4 10h16M8 3v4m8-4v4M8 14h2m4 0h2m-8 3h2",
  chart:"M4 3v17h17M9 15v-5m5 5V5m5 10v-3",
  grid:"M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z",
  user:"M16 8a4 4 0 1 1-8 0 4 4 0 1 1 8 0M4 21a8 7 0 0 1 16 0",
  users:"M12 8a4 4 0 1 1-8 0 4 4 0 1 1 8 0M2 20a6 6 0 0 1 12 0m2-16a4 4 0 0 1 0 8m1 2q5 1 5 6",
  book:"M12 6Q8 3 2 5v14q6-2 10 1 4-3 10-1V5q-6-2-10 1v14",
  clock:"M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0M12 7v5l4 2",
  flag:"M5 21V4q4-2 7 0t8 0v10q-4 2-8 0t-7 0",
  list:"M4 6h1m4 0h11M4 12h1m4 0h11M4 18h1m4 0h11",
  bell:"M18 9a6 6 0 0 0-12 0q0 6-3 8h18q-3-2-3-8M10 20q2 2 4 0",
  settings:"M3 7h5m4 0h9M3 17h10m4 0h4M12 7a2 2 0 1 1-4 0 2 2 0 1 1 4 0M17 17a2 2 0 1 1-4 0 2 2 0 1 1 4 0"
};
function StaffIcon({name}:{name:string}) {
  return <svg aria-hidden width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round"><path d={paths[name]}/></svg>;
}
