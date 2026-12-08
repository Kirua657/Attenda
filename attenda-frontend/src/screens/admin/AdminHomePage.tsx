import Link from "next/link";
import styles from "./AdminManager.module.css";

const groups = [
  {
    title: "授業を準備する",
    links: [
      ["lessons", "日付ごとの授業"],
      ["course-students", "授業に学生を追加"],
      ["seats", "座席を割り当てる"],
    ],
  },
  {
    title: "学生・教員・クラス",
    links: [
      ["students", "学生"],
      ["class-memberships", "クラス所属・出席番号"],
      ["teachers", "教員"],
      ["classes", "クラス"],
    ],
  },
  {
    title: "学期・授業の設定",
    links: [
      ["academic-terms", "学期"],
      ["subjects", "科目"],
      ["subject-types", "科目区分"],
      ["courses", "授業編成"],
      ["timetables", "時間割"],
      ["periods", "時限"],
      ["classrooms", "教室"],
    ],
  },
];

export default function AdminHomePage() {
  return <>
    <h1>管理ホーム</h1>
    <details className="panel">
      <summary>初めて設定するときの手順</summary>
      <ol>
        <li>学期、時限、クラスを登録します。</li>
        <li>教員と学生を登録し、学生の所属クラスと出席番号を設定します。</li>
        <li>科目区分と科目を用意し、授業編成で担当教員と出席基準を指定します。</li>
        <li>授業に学生を追加し、時間割と教室の座席配置を設定します。</li>
        <li>日付ごとの授業を作成し、受付開始前に座席を割り当てます。</li>
      </ol>
    </details>
    <div className={styles.homeGroups}>
      {groups.map(({ title, links }, index) => (
        <section key={title} className={index === 0 ? styles.priorityGroup : undefined}>
          <h2>{title}</h2>
          <ul className={styles.homeLinks}>
            {links.map(([resource, label]) => (
              <li key={resource}><Link href={`/admin/${resource}`}>
                {label}<span aria-hidden="true">→</span>
              </Link></li>
            ))}
          </ul>
        </section>
      ))}
    </div>
  </>;
}
