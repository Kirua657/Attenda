# Attenda バックエンド

Java 21 / Spring Boot 4.1.1 / PostgreSQL 17の出席管理APIです。認証と、受付開始から出席登録・終了・確定・理由付き訂正までを実装しています。画面は同じリポジトリの [attenda-frontend](../attenda-frontend/) にあります。

## 1 開発用DBを作る

以前作ったattenda_appがある前提です。PostgreSQLのサービスを起動し、PowerShellで接続します。

```powershell
& "C:/Program Files/PostgreSQL/17/bin/psql.exe" -h localhost -U postgres -d postgres
```

接続後のpsqlで実行します。既に存在するDBやユーザーは作り直しません。

```sql
-- attenda_appが未作成の場合だけ実行
CREATE ROLE attenda_app LOGIN;
\password attenda_app

-- 開発用と自動テスト用を分ける。既存なら作成は不要
CREATE DATABASE attenda_dev OWNER attenda_app;
CREATE DATABASE attenda_test OWNER attenda_app;
\q
```

以前の接続確認用attenda DBとは別名です。既存DBを削除・初期化するコマンドは使いません。業務テーブルを持つ別システムのDBを指定しないでください。

## 2 バックを起動する

このREADMEがあるフォルダーをVS Codeで開き、PowerShellで実行します。

```powershell
java -version
.\scripts\dev.ps1
```

DB用パスワードと、架空アカウント用に自分で決める検証用パスワードを入力します。検証用は12文字以上・UTF-8で72バイト以内です。ターミナルを閉じるまで環境変数で保持し、ファイルへ保存しません。DB接続先は既定でlocalhost:5432/attenda_dev、利用者はattenda_appです。変更する場合は起動前にDB_URL、DB_USERを設定します。

PowerShellの設定でps1の実行が拒否された場合は、実行ポリシーを変更せず、同じ内容をターミナルに直接入力できます。

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/attenda_dev'
$env:DB_USER = 'attenda_app'
$dbSecret = Read-Host 'DBパスワード' -AsSecureString
$env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', $dbSecret).Password
$devSecret = Read-Host '検証用パスワード（12文字以上）' -AsSecureString
$env:ATTENDA_DEV_PASSWORD = [System.Net.NetworkCredential]::new('', $devSecret).Password
$env:SPRING_PROFILES_ACTIVE = 'dev'
.\mvnw.cmd spring-boot:run
```

起動時にFlywayが未適用のDB変更を反映します。V4まで適用すると業務テーブルは21件です。devでは架空データも追加します。ブラウザーでhttp://localhost:8080/api/healthを開き、statusがok、dbが1なら成功です。

| ログインID | 役割 | 用途 |
| --- | --- | --- |
| teacher-demo | 教員 | 検証授業の担当者 |
| teacher-other | 教員 | 担当外の操作が拒否される確認 |
| student-a / student-b | 学生 | teacher-demoの授業対象者 |
| student-c | 学生 | teacher-demoの授業では対象外 |
| admin-demo | 管理者 | 件数表示と全授業の受付確認 |

パスワードは起動時に自分で設定した検証用の値です。同名アカウントのパスワードを毎起動で変更する処理はありません。devの初回登録時の値を使ってください。検証用の在籍状態はENROLLEDを使用しています。学校の正式な在籍状態コードは別途確認します。

検証授業は起動時から約50分間の架空授業です。当日に利用できる未確定の検証授業がない場合、再起動時に新しい行を追加します。確定済みの出席や過去授業は消しません。

## 3 テスト

起動中のバックとは別ターミナルで、専用のattenda_testを指定します。テスト用の固定パスワードは自動テスト内の架空データだけに使います。

```powershell
$env:DB_URL = 'jdbc:postgresql://localhost:5432/attenda_test'
$env:DB_USER = 'attenda_app'
$testDbSecret = Read-Host 'テストDBのパスワード' -AsSecureString
$env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', $testDbSecret).Password
.\mvnw.cmd test
```

統合テストはDB_URLのDB名末尾が_testでなければ、データ投入前に停止します。専用DBにはテストごとの架空授業が追加されます。テストのあと同じターミナルで開発起動する場合、DB_URLをattenda_devへ戻してください。

## コードの場所

| パッケージ | 内容 |
| --- | --- |
| auth | 本人情報・プロフィールと有効なアカウントの確認 |
| config | セッション認証、CSRF、パスワードハッシュ、Clock |
| attendance | DTO、参照SQL、業務判定とトランザクション、API |
| common | 共通エラーと入力不正のJSON応答 |
| admin | 管理者用の件数表示。管理CRUDの追加場所 |
| development | devだけで動く架空データの追加 |
| src/main/resources/db/migration | FlywayのSQL |

SQLの参照部分はAttendanceRepository、受付・登録・訂正の一括保存はAttendanceServiceにあります。Springのプロキシ越しに別Beanのフィールドを直接参照せず、コンストラクター注入かメソッドを使います。DB操作と履歴の保存を別々のトランザクションへ分けないでください。

## 次の作業

docs/team-guide.mdに担当と最初の依頼文、docs/api.mdに実装済みのAPI、docs/database.mdにDBの反映状況を記載しています。履歴の参照API、暫定集計、座席、管理CRUDを追加しました。docs/completion-guide.mdとdocs/api.mdで操作範囲と学校確認待ちを確認します。

停止はCtrl+Cです。適用済みのV1・V2 SQLは編集しません。今回のV3は参照用の索引追加のみです。新しいDB変更はV4以降を追加します。実運用でHTTPSへ公開する場合はSESSION_COOKIE_SECURE=trueを設定し、公開環境と学校の運用条件を別途確認します。

## 2026年12月2日の追加

要件v1.2の出席訂正、本人と担当教員の履歴、科目別の暫定集計、管理CRUD、座席配置版と割当を実装しました。
学校の正式規則・公開先・認証情報の配布は確認待ちのままです。詳細はdocs/completion-guide.mdを参照します。
V3は索引だけを追加し、20テーブル141列と既存データは維持します。バックアップ後にいつものDBへ接続して起動してください。
実DBの接続先はDB_URLで明示します。このPCで以前確認した接続先はattendaです。scripts/dev.ps1の既定attenda_devとは区別します。
テスト用DBは必ず別の末尾_testとし、通常のDBを使いません。
