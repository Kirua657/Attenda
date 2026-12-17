# 発表用DBを別のPCで準備する

情報エキスパート学科3年のS3A1、架空の学生30人、本館503、6科目を登録します。日程・履修者・成績は実演用です。初回投入日を基準に前後の授業を作ります。

S3A1 の学籍番号は 243154～243183、検証用3人は 263101～263103 です。ログインIDとは別です。担任は井上先生です。追加の演習は12時限の架空の実績です。出席番号01は公認欠席・遅刻・早退、02は基準未満、03は基準ちょうど、04は皆勤です。お知らせ2件は発表用DB内だけに登録します。

既存の5科目版はバックアップ後に手順3だけを実行できます。presentation-samples.sql は同じフォルダーに置いてください。

## 初回のみ

1. PostgreSQLで空のDBを作り、アプリのDB利用者を所有者にします。例は `createdb -h localhost -U postgres -O attenda_app attenda_presentation` です。既存の発表用DBを残して別の日程を作る場合は `attenda_presentation_20261214` のように数字を付け、以降も同じDB名を指定します。
2. VS Codeで `attenda-backend` を開き、PowerShellで次を実行します。DB接続パスワードと発表用のログインパスワードを順に入力します。発表用は12文字以上・UTF-8で72バイト以内です。

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\scripts\presentation.ps1 -Initialize
```

3. バックエンドの起動後、別のターミナルで同じフォルダーから次を実行します。PostgreSQLのバージョン・接続先・DB名は手順1に合わせます。

```powershell
& 'C:\Program Files\PostgreSQL\17\bin\psql.exe' -h localhost -p 5432 -U attenda_app -d attenda_presentation -f .\scripts\presentation-demo.sql
```

4. `COMMIT` が表示されたら、起動に使ったターミナルで Ctrl+C を押し、以下の普段の起動に切り替えます。5科目を投入済みのDBでは同じSQLを再実行しても名簿や出席記録を保持します。旧3科目版のDBがある場合は、新しい名前の空DBで手順1から実行してください。

## 普段の起動

バックエンド用ターミナルで次を実行します。専用DBの名前やポートを変えた場合は初回と普段の両方に、例えば `-Database attenda_presentation_20261214 -DbPort 5433` を付けます。

```powershell
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File .\scripts\presentation.ps1
```

フロントエンドは別のターミナルで `attenda-frontend` を開き、初回に `npm.cmd ci`、起動時に次を実行します。

```powershell
$env:API_BASE_URL = 'http://localhost:8080'
npm.cmd run dev
```

ブラウザーで http://localhost:3000 を開きます。学生と教員を同時に操作する場合は別のブラウザープロファイルを使います。

| 役割 | ログインID | 初回のパスワード |
| --- | --- | --- |
| 学生 | `presentation-01` ～ `presentation-30` | 初期設定で入力した発表用パスワード |
| 教員 | `presentation-teacher` | 同上 |
| 管理者 | `admin-demo` | 同上 |

この共通設定は空DBに作った発表アカウントの初期値です。既存アカウントで変更したパスワードはそのまま使えます。管理者が学生管理画面で新規登録した学生には、登録時に個別の初期パスワードが発行されます。

## 発表で確認する画面

- 当日の時間割は1限「卒業研究」、2限「SpringBoot（基礎）」、3限「実践システム開発演習」です。標準では2限が投入直後から受付中となり、学生01で登録を試せます。時間割どおりにする場合は初回のSQL実行で `-f` の前に `-c "SET attenda.demo_mode = 'fixed'"` を指定します。
- 学生01の科目別集計では、投入時の「SpringBoot（応用）」は確定8時限すべて出席、「プレゼンテーション技法」は確定8時限中、欠課2回・遅刻2回・早退1回です。遅刻と早退の合計3回が欠課1回に換算され、出席率はそれぞれ100%と62.5%になります。予定は各15時限、必要率は2/3なので、残り欠課可能数の見込みは5時限と2時限です。
- 当日の3授業は実演用で、休日にも生成します。ほかの授業は平日に配置し、当該年度の冬期休暇（12月19日〜1月6日）を避けます。日が経過して未確定の授業が発生すると見込みの表示も変わります。
