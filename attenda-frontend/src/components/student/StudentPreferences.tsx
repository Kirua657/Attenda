"use client";
import { createContext, useContext, useState, type ReactNode } from "react";
import styles from "./StudentUi.module.css";

const defaults = { showGaps: true, showRate: true, rateAlert: true, autoCamera: true };
type Preferences = typeof defaults;
type Key = keyof Preferences;

const Context = createContext<{
  values: Preferences;
  change: (key: Key, value: boolean) => void;
  failed: boolean;
} | null>(null);

function read(key: string): Preferences {
  try {
    const saved = JSON.parse(localStorage.getItem(key) ?? "{}");
    return {
      showGaps: saved.showGaps !== false,
      showRate: saved.showRate !== false,
      rateAlert: saved.rateAlert !== false,
      autoCamera: saved.autoCamera !== false,
    };
  } catch { return defaults; }
}

export function StudentPreferences({ userId, children }: { userId: string; children: ReactNode }) {
  const key = "attenda.student.preferences." + userId;
  const [values, setValues] = useState(() => read(key));
  const [failed, setFailed] = useState(false);
  function change(name: Key, value: boolean) {
    const next = { ...values, [name]: value };
    try {
      localStorage.setItem(key, JSON.stringify(next));
      setValues(next);
      setFailed(false);
    } catch { setFailed(true); }
  }
  return <Context.Provider value={{ values, change, failed }}>{children}</Context.Provider>;
}

export function usePreferences() {
  const context = useContext(Context);
  if (!context) throw new Error("StudentPreferences is required");
  return context;
}

const options = [
  ["showGaps", "空き時限を表示", "ホームに1〜4限の枠を表示します。"],
  ["showRate", "ホームに出席率を表示", "オフでも「出席状況」で確認できます。"],
  ["rateAlert", "出席率の注意を表示", "ホームの出席率欄に基準未満の科目数を表示します。"],
  ["autoCamera", "カメラを自動で起動", "許可済みならQR読取を開くと起動します。"],
] as const;

export function StudentOptions() {
  const { values, change, failed } = usePreferences();
  return <section className={styles.preferences} aria-labelledby="student-options">
    <h2 id="student-options">ホームとQR読取</h2>
    {options.map(([name, label, hint]) =>
      <label key={name}>
        <span>{label}<small id={name + "-hint"}>{hint}</small></span>
        <input type="checkbox" role="switch" checked={values[name]} aria-label={label}
          aria-describedby={name + "-hint"} onChange={e => change(name, e.target.checked)} />
      </label>
    )}
    {failed ? <p role="alert" className="error">保存できませんでした。ブラウザーの保存設定を確認してください。</p>
      : <p>このブラウザーにアカウントごとに保存されます。</p>}
  </section>;
}
