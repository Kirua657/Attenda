import TeacherLessonPage from "@/screens/teacher/TeacherLessonPage";
export default async function Page({ params }: { params: Promise<{ lessonId: string }> }) {
  const { lessonId } = await params;
  return <TeacherLessonPage key={lessonId} lessonId={lessonId} />;
}
