import Link from "next/link";
import type { ReactNode } from "react";
import styles from "./StudentUi.module.css";

const links = [
  ["/student/scan", "QR読取", "M8 4H4v4m12-4h4v4M4 16v4h4m12-4v4h-4M4 12h16"],
  ["/student/monthly", "時間割", "M4 5h16v15H4zM8 3v4m8-4v4M4 9h16M8 13h2m4 0h2m-8 4h2"],
  ["/student", "ホーム", "M3 10.5 12 3l9 7.5M5 9v11h5v-6h4v6h5V9"],
  ["/student/courses", "出席状況", "M4 4v16h16M8 16v-4m5 4V8m5 8V5"],
  ["/settings", "設定", "M10 3h4l.6 2.4 2 .9 2.2-1.2 2 3.5-1.7 1.9v2.9l1.7 1.9-2 3.5-2.2-1.2-2 .9L14 21h-4l-.6-2.5-2-.9-2.2 1.2-2-3.5 1.7-1.9v-2.9L3.2 8.6l2-3.5 2.2 1.2 2-.9L10 3ZM15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z"],
];

export default function StudentShell({ path, busy, error, onLogout, children }: {
  path: string;
  busy: boolean;
  error: string;
  onLogout: () => void;
  children: ReactNode;
}) {
  const inCourseDetail = path.startsWith("/student/courses/") || path === "/student/history";
  return <div className={styles.shell}>
    {inCourseDetail && <header className={styles.header}>
      <Link className={styles.headerAction} href="/student/courses"><span aria-hidden="true">‹</span> 出席状況に戻る</Link>
    </header>}
    <main className={styles.main}>
      {error && <p className="error" role="alert">{error}</p>}
      {children}
      {path === "/settings" && (
        <button className={`secondary ${styles.logout}`} disabled={busy} onClick={onLogout}>
          {busy ? "ログアウト中…" : "ログアウト"}
        </button>
      )}
    </main>
    <nav className={styles.nav} aria-label="学生メニュー">
      {links.map(([href, label, icon]) => {
        const inSection = href === "/student/courses" && inCourseDetail;
        return <Link key={href} href={href} className={href === "/student" ? styles.homeTab : undefined}
          aria-current={path === href ? "page" : inSection ? "location" : undefined}>
          <svg aria-hidden="true" viewBox="0 0 24 24" width="21" height="21"
            fill="none" stroke="currentColor" strokeWidth="1.75" strokeLinecap="round" strokeLinejoin="round">
            <path d={icon} />
          </svg>
          <span>{label}</span>
        </Link>;
      })}
    </nav>
  </div>;
}
