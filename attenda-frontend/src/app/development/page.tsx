import ConnectionCheck from "@/components/ConnectionCheck";
import Link from "next/link";
export default function Page() { return <main className="centered"><h1>開発環境の接続確認</h1><ConnectionCheck /><p><Link href="/login">ログイン画面へ</Link></p></main>; }
