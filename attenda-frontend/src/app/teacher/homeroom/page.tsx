import HomeroomPage from "@/screens/teacher/HomeroomPage";
export default async function Page({ searchParams }: { searchParams: Promise<{ classId?: string; termId?: string }> }) {
  const { classId = "", termId = "" } = await searchParams;
  return <HomeroomPage initialClassId={classId} initialTermId={termId} />;
}
