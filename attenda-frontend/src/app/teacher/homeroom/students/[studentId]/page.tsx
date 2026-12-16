import HomeroomStudentPage from "@/screens/teacher/HomeroomStudentPage";
export default async function Page({ params, searchParams }: { params: Promise<{ studentId: string }>; searchParams: Promise<{ termId?: string; classId?: string }> }) {
  const { studentId } = await params, { termId = "", classId = "" } = await searchParams;
  return <HomeroomStudentPage key={`${studentId}-${termId}`} studentId={studentId} termId={termId} classId={classId} />;
}
