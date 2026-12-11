export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string) { super(message); }
}
async function response<T>(res: Response): Promise<T> {
  if (res.status === 204) return undefined as T;
  const data = await res.json().catch(() => null);
  if (!res.ok) {
    if (res.status === 401 && !res.url.endsWith("/auth/login") && !res.url.endsWith("/auth/me")) window.dispatchEvent(new Event("attenda:unauthorized"));
    throw new ApiError(res.status, data?.code ?? "REQUEST_FAILED", data?.message ?? "通信に失敗しました。時間をおいて再度お試しください。");
  }
  if (data === null) throw new Error("応答を確認できませんでした。画面を更新してください。");
  return data as T;
}
export async function api<T>(path: string, options: { method?: "GET" | "POST" | "PATCH" | "PUT" | "DELETE"; body?: unknown; signal?: AbortSignal } = {}): Promise<T> {
  const method = options.method ?? "GET";
  const headers = new Headers();
  if (method !== "GET") {
    const csrf = await response<{ token: string; headerName: string }>(await fetch("/api/auth/csrf", { credentials: "include", cache: "no-store", signal: options.signal }));
    headers.set(csrf.headerName, csrf.token);
  }
  const form = options.body instanceof URLSearchParams;
  if (options.body !== undefined) headers.set("Content-Type", form ? "application/x-www-form-urlencoded" : "application/json");
  return response<T>(await fetch(path, { method, headers, credentials: "include", cache: "no-store", signal: options.signal,
    body: options.body === undefined ? undefined : form ? (options.body as URLSearchParams).toString() : JSON.stringify(options.body) }));
}
export function errorMessage(error: unknown): string { return error instanceof Error ? error.message : "通信状態を確認してください。"; }
