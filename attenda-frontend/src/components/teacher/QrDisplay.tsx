"use client";
import Image from "next/image";
import { useEffect, useState } from "react";
import QRCode from "qrcode";
import type { Qr } from "@/types/attendance";
import { errorMessage } from "@/lib/api";
import { time } from "@/lib/date";
export default function QrDisplay({ qr, projection = false }: { qr: Qr; projection?: boolean }) {
  const [src, setSrc] = useState(""), [error, setError] = useState(""), [remaining, setRemaining] = useState<number | null>(null);
  const imageSize = projection ? 720 : 320;
  useEffect(() => {
    let active = true;
    const deadline = performance.now() + qr.validForMs;
    QRCode.toDataURL(qr.qrPayload, { width: imageSize, margin: 4, errorCorrectionLevel: "M" }).then(v => { if (active) { setSrc(v); setError(""); } }).catch(e => { if (active) setError(errorMessage(e)); });
    const tick = () => setRemaining(Math.max(0, Math.ceil((deadline - performance.now()) / 1000)));
    const timer = window.setInterval(tick, 200); tick();
    return () => { active = false; clearInterval(timer); };
  }, [qr, imageSize]);
  const displaySize = projection ? imageSize : 280;
  return <div className="qr-display">
    {remaining === 0 ? <p role="status">新しいQRを待っています…</p> : src ?
      <Image src={src} width={displaySize} height={displaySize} unoptimized alt="学生の出席登録用QRコード" /> :
      <p>QRを準備しています…</p>}
    {error && <p role="alert" className="error">{error}</p>}
    {projection ? remaining !== null && remaining > 0 && <p className="qr-countdown">残り {remaining} 秒</p> :
      <p>有効期限 {time(qr.expiresAt)}{remaining !== null && `（残り${remaining}秒）`}</p>}
    {process.env.NODE_ENV === "development" && !projection && remaining !== 0 && <details><summary>検証用のQR文字列</summary><p className="token" data-testid="qr-token">{qr.qrPayload}</p></details>}
  </div>;
}
