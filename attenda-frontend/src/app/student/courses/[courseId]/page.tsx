import StudentCoursePage from "@/screens/student/StudentCoursePage";
export default async function Page({params}: {params: Promise<{courseId:string}>}) { const {courseId}=await params;return <StudentCoursePage courseId={courseId} />; }
