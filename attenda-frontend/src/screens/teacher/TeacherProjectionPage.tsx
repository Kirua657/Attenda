"use client";

import { useEffect, useState } from "react";
import { useAuth } from "@/components/common/AuthProvider";
import QrDisplay from "@/components/teacher/QrDisplay";
import { today } from "@/lib/date";
import { teacherApi } from "@/lib/teacher-api";
import { ApiError } from "@/lib/api";
import type { Qr } from "@/types/attendance";
import styles from "./TeacherProjectionPage.module.css";

const CHECK_INTERVAL_MS = 2_000;

export default function TeacherProjectionPage({ lessonId }: { lessonId: string }) {
  const { user, loading, error } = useAuth();
  const allowed = user?.role === "TEACHER" || user?.role === "ADMIN";
  const [qr, setQr] = useState<Qr | null>(null);
  const [caption, setCaption] = useState("");
  const [message, setMessage] = useState("QRを準備しています…");
  const [fullscreen, setFullscreen] = useState(false);
  const [fullscreenError, setFullscreenError] = useState("");

  useEffect(() => {
    const update = () => setFullscreen(Boolean(document.fullscreenElement));
    document.addEventListener("fullscreenchange", update);
    return () => document.removeEventListener("fullscreenchange", update);
  }, []);

  useEffect(() => {
    if (!allowed) return;
    const control = new AbortController();
    void teacherApi.lessons(today(), control.signal)
      .then(({ items }) => {
        const lesson = items.find(item => item.lessonId === lessonId);
        if (lesson && !control.signal.aborted) setCaption(`${lesson.periodNo ? lesson.periodNo + "限・" : ""}${lesson.subjectName}`);
      }).catch(() => { /* 科目名を取得できなくてもQRの更新を続ける */ });
    let timer: ReturnType<typeof setTimeout>;

    async function refresh() {
      try {
        const current = await teacherApi.currentQr(lessonId, control.signal);
        if (control.signal.aborted) return;
        setQr(previous => previous?.qrPayload === current.qrPayload && previous.expiresAt === current.expiresAt
          ? previous : current);
        timer = setTimeout(refresh, Math.min(CHECK_INTERVAL_MS, Math.max(250, current.refreshAfterMs)));
      } catch (e) {
        if (control.signal.aborted) return;
        setQr(null);
        if (e instanceof ApiError && e.code === "ATTENDANCE_CLOSED") {
          setMessage("出席の受付は終了しました。");
        } else if (e instanceof ApiError && (e.status === 401 || e.status === 403 || e.status === 404)) {
          setMessage("この授業のQRを表示できません。");
        } else {
          setMessage("QRを更新できません。再試行しています。");
          timer = setTimeout(refresh, CHECK_INTERVAL_MS);
        }
      }
    }
    timer = setTimeout(refresh, 0);
    return () => {
      clearTimeout(timer);
      control.abort();
    };
  }, [allowed, lessonId]);

  async function toggleFullscreen() {
    setFullscreenError("");
    try {
      if (document.fullscreenElement) {
        await document.exitFullscreen();
      } else {
        await document.documentElement.requestFullscreen();
      }
    } catch {
      setFullscreenError("全画面に切り替えられませんでした。");
    }
  }

  return <main className={styles.projection}>
    {allowed && <div className={styles.controls}>
      <button type="button" className="secondary compact" onClick={() => void toggleFullscreen()}>
        {fullscreen ? "全画面を解除" : "全画面"}
      </button>
      {fullscreenError && <p role="status">{fullscreenError}</p>}
    </div>}
    <div className={styles.content}>
      <h1>{allowed && qr && caption ? `${caption} ｜ 出席受付中` : "出席用QRコード"}</h1>
      {allowed && qr ? <QrDisplay key={qr.qrPayload} qr={qr} projection /> :
        <p className={styles.status} role="status">
          {loading ? "確認中…" : allowed ? message : error ? "Attendaに接続できません。" : "教員画面から開いてください。"}
        </p>}
    </div>
  </main>;
}
