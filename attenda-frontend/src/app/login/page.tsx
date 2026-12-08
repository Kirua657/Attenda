import { Suspense } from "react";
import LoginPage from "@/screens/auth/LoginPage";

export default function Page() {
  return <Suspense fallback={<main className="centered">読み込み中…</main>}><LoginPage /></Suspense>;
}
