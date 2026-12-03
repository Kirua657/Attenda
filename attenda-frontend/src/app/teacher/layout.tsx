import AppShell from "@/components/common/AppShell";
export default function Layout({ children }: { children: React.ReactNode }) { return <AppShell roles={["TEACHER", "ADMIN"]}>{children}</AppShell>; }
