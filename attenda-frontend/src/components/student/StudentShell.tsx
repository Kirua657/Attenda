import PasswordOptions from "../common/PasswordOptions";
import Link from "next/link";
import type { ReactNode } from "react";
import styles from "./StudentUi.module.css";

const links = [
  ["/student", "ホーム"],
  ["/student/scan", "QR読取"],
  ["/student/courses", "対象科目"],
];

export default function StudentShell({ path, busy, error, onLogout, children }: {
  path: string;
  busy: boolean;
  error: string;
  onLogout: () => void;
  children: ReactNode;
}) {
  const back = path.startsWith("/student/courses/") || path === "/student/history"
    ? "/student/courses"
    : "/student";
  return <div className={styles.shell}>
    <header className={styles.header}>
      <Link className={styles.brand} href="/student">Attenda</Link>
      {path === "/student" ? (
        <button className={styles.headerAction} disabled={busy} onClick={onLogout}>ログアウト</button>
      ) : <Link className={styles.headerAction} href={back}>戻る</Link>}
    </header>
    <main className={styles.main}>
      {error && <p className="error" role="alert">{error}</p>}
      {children}
      {path === "/student" && <div className={styles.account}><PasswordOptions /></div>}
    </main>
    <nav className={styles.nav} aria-label="学生メニュー">
      {links.map(([href, label]) => {
        const inCourses = href === "/student/courses" &&
          (path.startsWith("/student/courses/") || path === "/student/history");
        return <Link key={href} href={href}
          aria-current={path === href ? "page" : inCourses ? "location" : undefined}>{label}</Link>;
      })}
    </nav>
  </div>;
}
