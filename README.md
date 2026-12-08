# Attenda

教員がQRコードで出席を受け付け、学生がスマートフォンから登録する出席管理Webシステムです。

- 学生は今日の授業、QR出席登録、科目別の出席履歴・集計を利用できます。
- 教員はQR受付、教室のスクリーンへのQR投影、名簿・座席表の確認、出席の確定と理由付き訂正を行えます。
- Attenda GuardはQRを自動更新し、確認が必要な出席登録を教員に表示します。
- 管理者は学生・教員・科目・時間割・授業対象者・教室の座席を設定できます。

## VS Codeでの起動手順（Windows）

Git、Java 21、Node.js 24、PostgreSQL 17を使用します。VS CodeのターミナルはPowerShellを使います。

### 1. 初回はリポジトリを取得する

```powershell
New-Item -ItemType Directory -Force C:\dev
Set-Location C:\dev
git clone https://github.com/Kirua657/Attenda.git attenda-personal
```

VS Codeの「ファイル」→「フォルダーを開く」で `C:\dev\attenda-personal` を開きます。取得済みの場合は、そのフォルダーのターミナルで `git pull --ff-only origin main` を実行します。

PostgreSQLを起動します。初めてセットアップするPCは、開発用の `attenda_dev` とDBユーザー `attenda_app` を準備します。 [DBの作り方](attenda-backend/README.md#1-開発用dbを作る)

### 2. ターミナル1でバックエンドを起動する

VS Codeで「ターミナル」→「新しいターミナル」を開きます。

```powershell
Set-Location C:\dev\attenda-personal\attenda-backend
.\scripts\dev.ps1
```

先にPostgreSQLの `attenda_app` 用パスワード、次にAttendaの架空アカウント用パスワードを入力します。架空アカウント用は12文字以上です。すでにアカウントがある場合は、そのDBで最初に設定した値を使います。

既定の接続先は `attenda_dev` です。以前から使っているDBが `attenda` の場合は、起動コマンドの前に同じターミナルで次を実行します。

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/attenda'
```

バックエンドが起動したらターミナルを開いたままにします。PowerShellがスクリプト実行を拒否した場合は、バックエンドの手順にある直接入力用コマンドを使えます。 [バックエンドの起動手順](attenda-backend/README.md#2-バックを起動する)

### 3. ターミナル2でフロントエンドを起動する

VS Codeのターミナル欄で「＋」を押し、別のPowerShellを開きます。

```powershell
Set-Location C:\dev\attenda-personal\attenda-frontend
npm.cmd ci
npm.cmd run dev
```

`npm.cmd ci` は初回と `package-lock.json` が更新されたときに実行します。普段の起動は `npm.cmd run dev` です。

### 4. 画面を開いて確認する

1. [Attendaを開く](http://localhost:3000/)をクリックします。
2. 教員は `teacher-demo`、学生は `student-a` でログインします。パスワードはバック起動時に指定した架空アカウント用の値です。両方を同時に試す場合は通常ウィンドウとシークレットウィンドウを使います。
3. 教員が授業を開いて「基準を確定して受付開始」を押します。「QRを大きく表示」で別ウィンドウが開いたら、教室のスクリーンへ移して「全画面」を押します。受付終了は教員の元の画面から行います。

接続を確認する場合は、別のPowerShellで `Invoke-RestMethod http://localhost:3000/api/health` を実行します。`status` が `ok`、`db` が `1` ならフロントからDBまでつながっています。終了時は、起動した2つのターミナルでそれぞれ `Ctrl+C` を押します。

スマートフォン実機で試す場合は、スマートフォンからアクセスできるHTTPSのURLを使います。 [フロントエンドの検証手順](attenda-frontend/README.md#確認コマンド)

## 開発資料

- [API仕様](attenda-backend/docs/api.md)
- [DBとFlywayの変更](attenda-backend/docs/database.md)
- [出席判定と集計](attenda-backend/docs/attendance-rules.md)
- [発表用データと学校の時間割](attenda-backend/docs/presentation-demo.md)
