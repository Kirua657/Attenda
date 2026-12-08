"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import jsQR from "jsqr";
import { errorMessage } from "@/lib/api";
import styles from "./StudentUi.module.css";
export default function QrScanner({ onRead, disabled }: { onRead: (text: string) => void; disabled: boolean }) {
  const video = useRef<HTMLVideoElement>(null), stream = useRef<MediaStream | null>(null), frame = useRef(0), generation = useRef(0);
  const [running, setRunning] = useState(false), [opening, setOpening] = useState(false), [error, setError] = useState("");
  const stop = useCallback(() => {
    generation.current++; cancelAnimationFrame(frame.current);
    stream.current?.getTracks().forEach(track => track.stop()); stream.current = null;
    if (video.current) video.current.srcObject = null;
    setRunning(false); setOpening(false);
  }, []);
  useEffect(() => {
    const hidden = () => { if (document.hidden) stop(); };
    document.addEventListener("visibilitychange", hidden);
    return () => { stop(); document.removeEventListener("visibilitychange", hidden); };
  }, [stop]);
  const start = useCallback(async () => {
    if (opening || running || disabled) return;
    if (!navigator.mediaDevices?.getUserMedia) { setError("カメラを利用できません。HTTPSの接続とブラウザーの対応を確認してください。"); return; }
    setOpening(true); setError(""); const current = ++generation.current;
    try {
      const media = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: "environment" } }, audio: false });
      if (generation.current !== current || !video.current) { media.getTracks().forEach(t => t.stop()); return; }
      stream.current = media; video.current.srcObject = media; await video.current.play();
      if (generation.current !== current) return;
      setRunning(true); setOpening(false);
      const canvas = document.createElement("canvas"), ctx = canvas.getContext("2d", { willReadFrequently: true });
      let last = 0;
      function tick(timestamp: number) {
        if (generation.current !== current || !video.current || !ctx) return;
        if (timestamp - last > 150 && video.current.readyState >= 2) {
          last = timestamp; const v = video.current;
          const scale = Math.min(1, 640 / v.videoWidth);
          canvas.width = Math.floor(v.videoWidth * scale); canvas.height = Math.floor(v.videoHeight * scale);
          if (canvas.width && canvas.height) {
            ctx.drawImage(v, 0, 0, canvas.width, canvas.height);
            const pixels = ctx.getImageData(0, 0, canvas.width, canvas.height);
            const code = jsQR(pixels.data, pixels.width, pixels.height);
            if (code) { stop(); onRead(code.data); return; }
          }
        }
        frame.current = requestAnimationFrame(tick);
      }
      frame.current = requestAnimationFrame(tick);
    } catch (e) { if (generation.current === current) { stop(); setError(e instanceof DOMException && e.name === "NotAllowedError" ? "カメラが許可されていません。ブラウザーの設定で許可してから、もう一度お試しください。" : errorMessage(e)); } }
  }, [disabled, opening, running, onRead, stop]);
  const attempted = useRef(false);
  useEffect(() => {
    if (attempted.current || disabled || !navigator.permissions) return;
    let active = true;
    void navigator.permissions.query({ name: "camera" as PermissionName }).then(permission => {
      if (!active || document.hidden || attempted.current || opening || running) return;
      attempted.current = true;
      if (permission.state === "granted") void start();
    }).catch(() => { /* 権限照会に非対応の場合は手動で開始 */ });
    return () => { active = false; };
  }, [disabled, opening, running, start]);
  return <>
    <div className={styles.scannerFrame}>
      <video ref={video} muted playsInline className="camera" aria-label="QR読取カメラ" />
      <span className={styles.scannerGuide} aria-hidden="true" />
    </div>
    <p className={styles.scanHint}>枠内にQRコードを合わせてください。</p>
    {error && <p className="error" role="alert">{error} カメラが使えない場合は、担当教員に出席確認を依頼してください。</p>}
    <div className="actions">
      <button onClick={() => { attempted.current = true; void start(); }} disabled={disabled || opening || running}>{opening ? "カメラを準備中…" : "カメラを開始"}</button>
      {(opening || running) && <button className="secondary" onClick={stop}>停止</button>}
    </div>
  </>;
}
