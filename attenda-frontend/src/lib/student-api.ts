import { api } from "./api";
import type { Lesson, Registration } from "@/types/attendance";
export const studentApi = {
  lessons: (date: string, signal?: AbortSignal) => api<{ items: Lesson[] }>(`/api/student/lessons?date=${encodeURIComponent(date)}`, { signal }),
  register: (qrToken: string) => api<Registration>("/api/student/attendances", { method: "POST", body: { qrToken } }),
};
