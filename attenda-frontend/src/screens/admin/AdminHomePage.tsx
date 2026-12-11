import Link from "next/link";
import styles from "./AdminManager.module.css";
import board from "./Monthly.module.css";
import AdminOperations from "./AdminOperations";

const groups = [
  { title: "授業と履修者", links: [
    ["courses","授業編成"],["course-students","授業に学生を追加"],["seats","座席を割り当てる"],["subjects","科目"],
  ] },
  { title: "学生・教員・クラス", links: [
    ["students","学生"],["teachers","教員"],["classes","クラス"],["class-memberships","クラス所属・出席番号"],
  ] },
];
export default function AdminHomePage() {
  return <>
    <h1>管理ホーム</h1>
    <section className={board.feature}>
      <div><h2>月間時間割</h2><p>クラスごとに授業を配置し、教員と履修者に公開します。</p></div>
      <Link href="/admin/monthly" className="button">時間割を作成・編集 →</Link>
    </section>
    <p className={board.sub}><Link href="/admin/calendar-events">学校行事・休暇を設定</Link>　<Link href="/admin/lessons">日付ごとの授業を管理</Link></p>
    <AdminOperations />
    <div className={styles.homeGroups}>
      {groups.map(group=><section key={group.title}><h2>{group.title}</h2>
        <ul className={styles.homeLinks}>{group.links.map(([path,label])=>
          <li key={path}><Link href={"/admin/"+path}>{label}<span aria-hidden>→</span></Link></li>)}</ul></section>)}
    </div>
    <details className={board.settings}>
      <summary>学期・教室などの基本設定</summary>
      <ul className={styles.homeLinks}>{[["academic-terms","学期"],["periods","時限"],["classrooms","教室"],["subject-types","科目区分"],["timetables","曜日別の標準時間割"]].map(([path,label])=>
        <li key={path}><Link href={"/admin/"+path}>{label}<span aria-hidden>→</span></Link></li>)}</ul>
    </details>
    <details className={board.settings}>
      <summary>初めて設定するときの手順</summary>
      <ol>
        <li>学期、時限、クラスを登録します。本館・別館の教室と標準の座席配置は登録済みです。学校外などの教室だけ教室管理で追加します。</li>
        <li>教員と学生を登録し、所属クラスと出席番号を設定します。</li>
        <li>科目区分と科目を用意し、授業編成で担当教員と出席基準を指定します。</li>
        <li>授業に学生を追加します。合同授業は参加クラスの学生を同じ授業に登録します。</li>
        <li>月間時間割に授業を割り当て、公開後に座席を割り当てます。</li>
      </ol>
    </details>
  </>;
}
