"use client";
import styles from "./AdminManager.module.css";

export type IssuedAccount = { studentNo: string; displayName: string; loginId: string; initialPassword: string };

function csvCell(value: string) {
  return /[",\r\n]/.test(value) ? `"${value.replaceAll('"', '""')}"` : value;
}

/** 自動で作った学生の初期パスワード。サーバーには残らないため、この画面を閉じると再表示できない。 */
export default function IssuedPasswords({ accounts, close }: { accounts: IssuedAccount[]; close: () => void }) {
  const csv = "﻿" + [["学籍番号", "氏名", "ログインID", "初期パスワード"],
    ...accounts.map(a => [a.studentNo, a.displayName, a.loginId, a.initialPassword])]
    .map(row => row.map(csvCell).join(",")).join("\r\n") + "\r\n";
  const day = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Tokyo" }).format(new Date()).replaceAll("-", "");
  return <section className={`panel ${styles.issued}`} aria-labelledby="issued-heading">
    <h2 id="issued-heading">初期パスワードを発行しました（{accounts.length}人）</h2>
    <p className="notice">初期パスワードはこの画面でしか確認できません。閉じる前にCSVで保存するか控えて、本人だけに伝えてください。初回ログイン時に本人が新しいパスワードへ変更します。</p>
    <div className="table-scroll"><table className={styles.table}>
      <thead><tr><th>学籍番号</th><th>氏名</th><th>ログインID</th><th>初期パスワード</th></tr></thead>
      <tbody>{accounts.map(a => <tr key={a.loginId}>
        <td>{a.studentNo}</td><td>{a.displayName}</td><td>{a.loginId}</td><td><output className={styles.password}>{a.initialPassword}</output></td>
      </tr>)}</tbody>
    </table></div>
    <div className="actions">
      <a className="button" href={"data:text/csv;charset=utf-8," + encodeURIComponent(csv)} download={`初期パスワード_${day}.csv`}>CSVで保存</a>
      <button type="button" className="secondary" onClick={() => {
        if (confirm("閉じると初期パスワードは二度と表示できません。保存または控えは済みましたか？")) close();
      }}>控えたので閉じる</button>
    </div>
  </section>;
}
