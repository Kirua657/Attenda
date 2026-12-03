import type { Metadata } from "next";
import type { ReactNode } from "react";
import "./globals.css";
import { AuthProvider } from "@/components/common/AuthProvider";

export const metadata: Metadata = {
  title: "Attenda 出席管理",
  description: "学生の出席登録と教員の出席管理",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return <html lang="ja"><body><AuthProvider>{children}</AuthProvider></body></html>;
}
