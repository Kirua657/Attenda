"use client";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import { home, useAuth } from "@/components/common/AuthProvider";
export default function LoginPage() {
  const params = useSearchParams();
  const router = useRouter(), { user, refresh, sessionExpired } = useAuth();
  const [busy, setBusy] = useState(false), [error, setError] = useState("");
  useEffect(() => { if (user) router.replace(home(user)); }, [user, router]);
  async function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError("");
    const data = new FormData(event.currentTarget);
    try {
      await api("/api/auth/login", { method: "POST", body: new URLSearchParams({ loginId: String(data.get("loginId")).trim(), password: String(data.get("password")) }) });
      const u = await refresh(); if (u) router.replace(home(u)); else setError("ログイン状態を確認できませんでした。再度お試しください。");
    } catch (e) { setError(errorMessage(e)); } finally { setBusy(false); }
  }
  return <main className="login-wrap"><div className="login-card"><p className="brand">Attenda</p><p className="eyebrow">出席管理Webシステム</p><h1>ログイン</h1><p className="muted">学校から案内されたアカウントでログインしてください。</p>
    {params.get("changed") === "1" && <p className="notice" role="status">パスワードを変更しました。新しいパスワードでログインしてください。</p>}
    {sessionExpired && !error && <p role="status" className="notice">ログインの有効期限が切れました。もう一度ログインしてください。</p>}
    <form onSubmit={submit}><label>ログインID<input name="loginId" autoComplete="username" required maxLength={50} /></label>
      <label>パスワード<input name="password" type="password" autoComplete="current-password" required maxLength={200} /></label>
      {error && <p className="error" role="alert">{error}</p>}<button type="submit" disabled={busy}>{busy ? "確認中…" : "ログイン"}</button></form>
    <details className="login-help"><summary>パスワードを忘れた場合</summary><p>学校の管理者に本人確認を依頼してください。発行された仮パスワードは24時間以内に変更してください。</p></details>
    {process.env.NODE_ENV === "development" && <Link className="subtle-link" href="/development">開発環境の接続確認</Link>}</div><p className="login-foot">日々の出席を、確かな記録に。</p></main>;
}
