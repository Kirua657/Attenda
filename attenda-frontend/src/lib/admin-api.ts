import { api } from "./api";
import type { AdminRow, PageResult } from "@/types/reporting";
export async function allRows(resource: string, signal?: AbortSignal): Promise<AdminRow[]> {
  const first = await api<PageResult<AdminRow>>(`/api/admin/${resource}?pageSize=200`, { signal });
  const items = [...first.items];
  for (let page = 2; items.length < first.total; page++) {
    const result = await api<PageResult<AdminRow>>(`/api/admin/${resource}?pageSize=200&page=${page}`, { signal });
    if (result.items.length === 0) break;
    items.push(...result.items);
  }
  return items;
}
