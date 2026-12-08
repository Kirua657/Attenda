import type { Metadata } from "next";
import { notFound } from "next/navigation";
import TeacherProjectionPage from "@/screens/teacher/TeacherProjectionPage";

export const metadata: Metadata = { title: "出席用QRコード | Attenda" };

export default async function Page({ params }: { params: Promise<{ lessonId: string }> }) {
  const { lessonId } = await params;
  if (!/^[1-9][0-9]{0,18}$/.test(lessonId)) notFound();
  return <TeacherProjectionPage key={lessonId} lessonId={lessonId} />;
}
