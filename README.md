# Attenda

教員がQRコードで出席を受け付け、学生がスマートフォンから登録する出席管理Webシステムです。

- 学生は今日の授業、QR出席登録、科目別の出席履歴・集計を利用できます。
- 教員はQR受付、名簿・座席表の確認、出席の確定と理由付き訂正を行えます。
- Attenda GuardはQRを自動更新し、確認が必要な出席登録を教員に表示します。
- 管理者は学生・教員・科目・時間割・授業対象者・教室の座席を設定できます。

## 起動

Java 21、Node.js 24、PostgreSQL 17を使用します。

1. [バックエンドの手順](attenda-backend/README.md)に沿って開発用DBを準備し、`attenda-backend` で `.\scripts\dev.ps1` を実行します。
2. 別のPowerShellで `attenda-frontend` を開き、`npm.cmd ci` と `npm.cmd run dev` を順に実行します。 [フロントエンドの手順](attenda-frontend/README.md)
3. [ローカルのAttenda](http://localhost:3000/)を開きます。ログインにはバックエンドの手順にある架空アカウントを使います。

## 開発資料

- [API仕様](attenda-backend/docs/api.md)
- [DBとFlywayの変更](attenda-backend/docs/database.md)
- [出席判定と集計](attenda-backend/docs/attendance-rules.md)
- [発表用データと学校の時間割](attenda-backend/docs/presentation-demo.md)
