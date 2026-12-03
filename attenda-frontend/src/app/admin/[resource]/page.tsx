import AdminManager from "@/screens/admin/AdminManager";
import SeatManager from "@/screens/admin/SeatManager";
export default async function Page({params,searchParams}: {params:Promise<{resource:string}>;searchParams:Promise<{q?:string}>}){const {resource}=await params;const {q}=await searchParams;return resource==="seats"?<SeatManager />:<AdminManager key={`${resource}-${q ?? ""}`} resourceName={resource} initialQuery={q ?? ""} />;}
