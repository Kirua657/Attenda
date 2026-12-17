"use client";

import { StudentOptions } from "@/components/student/StudentPreferences";
import AppShell, { TeacherLogout } from "@/components/common/AppShell";
import { useAuth } from "@/components/common/AuthProvider";
import PasswordOptions from "@/components/common/PasswordOptions";
import styles from "./Settings.module.css";

const labels = { STUDENT: "学生", TEACHER: "教員", ADMIN: "管理者" };

export default function SettingsPage() {
  const { user } = useAuth();
  return <AppShell roles={["STUDENT", "TEACHER", "ADMIN"]}>
    <h1>設定</h1>
    {user?.role==="TEACHER" ? <div className="faculty-settings">
      <section className="panel">
        <h2>プロフィール</h2>
        <div className="faculty-profile"><span className="staff-avatar" aria-hidden>{user.displayName.slice(0,1)}</span>
          <div><strong>{user.displayName}</strong><div className="muted">教員</div></div>
        </div>
      </section>
      <section className="panel">
        <h2>セキュリティ</h2>
        <div className="faculty-setting">
          <div><strong>パスワード</strong><p className="muted">変更すると、すべての端末で再ログインが必要です。</p></div>
          <PasswordOptions />
        </div>
        <div className="faculty-setting">
          <strong>この端末での利用を終了</strong>
          <TeacherLogout.Consumer>{button=>button}</TeacherLogout.Consumer>
        </div>
      </section>
    </div> : user && <section className={styles.card} aria-labelledby="account-title">
      <h2 id="account-title">アカウント</h2>
      <div className={styles.identity}>
        <strong>{user.displayName}</strong>
        <span>{labels[user.role]}</span>
      </div>
      <div className={styles.action}>
        <p>パスワードを変更すると、すべての端末で再ログインが必要です。</p>
        <PasswordOptions />
      </div>
    </section>}
    {user?.role === "STUDENT" && <StudentOptions />}
  </AppShell>;
}
