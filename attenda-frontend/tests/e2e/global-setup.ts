import { request } from "@playwright/test";
import type { FullConfig } from "@playwright/test";
export default async function setup(config: FullConfig) {
  const baseURL = config.projects[0].use.baseURL;
  if (!baseURL || !["localhost", "127.0.0.1", "[::1]"].includes(new URL(baseURL).hostname)) throw new Error("結合テストは架空データのローカル検証アプリで実行してください。");
  if (!process.env.ATTENDA_DEV_PASSWORD) throw new Error("検証アカウント用のATTENDA_DEV_PASSWORDを設定してください。");
  const api = await request.newContext({ baseURL });
  const deadline = Date.now() + 60_000;
  try {
    while (Date.now() < deadline) {
      try { const r = await api.get("/api/health", { timeout: 2000 }); if (r.ok()) { const health = await r.json() as { status: string; db: number }; if (health.status === "ok" && health.db === 1) return; } } catch { /* the processes may still be starting */ }
      await new Promise(resolve => setTimeout(resolve, 500));
    }
    throw new Error("フロント経由のバック・DB接続確認が成功しません。起動ログと接続先を確認してください。");
  } finally { await api.dispose(); }
}
