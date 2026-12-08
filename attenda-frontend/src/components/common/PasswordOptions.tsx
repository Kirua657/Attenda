"use client";
import { useEffect, useRef, useState } from "react";
import { api, errorMessage } from "@/lib/api";
import { useAuth } from "./AuthProvider";
import type { AdminRow } from "@/types/reporting";

export function PasswordDialog({ target, close, required = false }: {
  target?: AdminRow; close?: () => void; required?: boolean;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  const [busy, setBusy] = useState(false);
  const [temporary, setTemporary] = useState("");
  const [error, setError] = useState("");
  const { refresh } = useAuth();
  useEffect(() => { ref.current?.showModal(); }, []);
  async function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form);
    const currentPassword = String(data.get("currentPassword"));
    const newPassword = String(data.get("newPassword"));
    if (!target && newPassword !== data.get("confirm")) {
      setError("新しいパスワードが一致しません。");
      return;
    }
    setBusy(true);
    setError("");
    try {
      if (target) {
        const result = await api<{ temporaryPassword: string }>(`/api/admin/users/${target.userId}/reset-password`, {
          method: "POST", body: { currentPassword, loginId: target.loginId },
        });
        form.reset();
        setTemporary(result.temporaryPassword);
      } else {
        await api("/api/auth/password", { method: "POST", body: { currentPassword, newPassword } });
        window.location.replace("/login?changed=1");
      }
    } catch (e) { setError(errorMessage(e)); }
    finally { setBusy(false); }
  }
  async function logout() {
    setBusy(true);
    try { await api("/api/auth/logout", { method: "POST" }); await refresh(); }
    catch (e) { setError(errorMessage(e)); } finally { setBusy(false); }
  }
  return <dialog ref={ref} aria-labelledby="password-title" onCancel={event => {
    if (busy || required || temporary) event.preventDefault(); else close?.();
  }}>
    <p className="eyebrow">アカウント設定</p>
    <h2 id="password-title">{target ? "仮パスワードの発行" : required ? "初回パスワードの変更" : "パスワード変更"}</h2>
    {target && <p className="notice">{target.label} ／ {target.loginId}</p>}
    {temporary ? <>
      <p>本人にのみ安全な方法で伝えてください。24時間有効で、この画面を閉じると再表示できません。</p>
      <output className="temporary-secret">{temporary}</output>
      <button onClick={close}>控えて閉じる</button>
    </> : <form onSubmit={submit}>
      <p className="muted">{target ? "発行すると以前のパスワードとログイン状態は無効になります。" :
        "12文字以上、UTF-8で72バイト以内。変更後はすべての端末で再ログインが必要です。"}</p>
      <label>{target ? "管理者本人のパスワード" : required ? "仮パスワード" : "現在のパスワード"}
        <input type="password" name="currentPassword" autoComplete="current-password" required maxLength={200} />
      </label>
      {target ? <label className="check"><input type="checkbox" required />対象者の本人確認を行いました</label> : <>
        <label>新しいパスワード<input type="password" name="newPassword" minLength={12} maxLength={72} required autoComplete="new-password" /></label>
        <label>もう一度入力<input type="password" name="confirm" minLength={12} maxLength={72} required autoComplete="new-password" /></label>
      </>}
      {error && <p role="alert" className="error">{error}</p>}
      <div className="actions">
        <button disabled={busy}>{target ? "仮パスワードを発行" : "変更して再ログイン"}</button>
        <button type="button" className="secondary" disabled={busy} onClick={required ? logout : close}>
          {required ? "ログアウト" : "キャンセル"}
        </button>
      </div>
    </form>}
  </dialog>;
}

export default function PasswordOptions() {
  const [open, setOpen] = useState(false);
  return <>
    <button className="secondary compact" onClick={() => setOpen(true)}>パスワード変更</button>
    {open && <PasswordDialog close={() => setOpen(false)} />}
  </>;
}
