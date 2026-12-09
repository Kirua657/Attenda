"use client";

import AppShell from "@/components/common/AppShell";
import { useAuth } from "@/components/common/AuthProvider";
import PasswordOptions from "@/components/common/PasswordOptions";
import styles from "./Settings.module.css";

const labels = { STUDENT: "学生", TEACHER: "教員", ADMIN: "管理者" };

export default function SettingsPage() {
  const { user } = useAuth();
  return <AppShell roles={["STUDENT", "TEACHER", "ADMIN"]}>
    <h1>設定</h1>
    {user && <section className={styles.card} aria-labelledby="account-title">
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
  </AppShell>;
}
