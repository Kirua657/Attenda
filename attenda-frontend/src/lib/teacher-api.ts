import { api } from "./api";
import type { Correction, Lesson, OpenInput, Qr, Roster } from "@/types/attendance";
export const teacherApi = {
  lessons: (date: string, signal?: AbortSignal) => api<{ items: Lesson[] }>(`/api/teacher/lessons?date=${encodeURIComponent(date)}`, { signal }),
  roster: (id: string, signal?: AbortSignal) => api<Roster>(`/api/teacher/lessons/${id}/roster`, { signal }),
  open: (id: string, body: OpenInput) => api<Qr>(`/api/teacher/lessons/${id}/open`, { method: "POST", body }),
  currentQr: (id: string, signal?: AbortSignal) => api<Qr>(`/api/teacher/lessons/${id}/qr/current`, { method: "POST", signal }),
  close: (id: string) => api<Roster>(`/api/teacher/lessons/${id}/close`, { method: "POST" }),
  finalize: (id: string) => api<Roster>(`/api/teacher/lessons/${id}/finalize`, { method: "POST" }),
  correct: (id: string, body: Correction) => api<Roster>(`/api/teacher/attendances/${id}`, { method: "PATCH", body }),
  verify: (id: string, reason: string) => api<Roster>(`/api/teacher/attendances/${id}/verify`, { method: "POST", body: { reason } }),
};
