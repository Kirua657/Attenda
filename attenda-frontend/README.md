# Attenda フロントエンド

Next.js 16.4.6 / React 19.3.0 / TypeScriptの出席管理画面です。バックとDBを先に起動してから確認します。

## 起動

このREADMEがあるフォルダーをVS Codeで開き、PowerShellで実行します。

```powershell
node --version
npm.cmd ci
npm.cmd run dev
```

Node.jsは24系を使います。http://localhost:3000を開くとログイン画面になります。検証アカウントのIDとパスワードはバックのREADMEを確認してください。停止はCtrl+Cです。

API呼出先は/apiから始まる同一オリジンのURLです。Next.jsが既定でhttp://localhost:8080へ転送します。変更する場合は.env.exampleを.env.localへコピーしてAPI_BASE_URLを設定し、フロントを再起動します。NEXT_PUBLICの変数へパスワードやQRトークンを置きません。

## 画面と作業場所

| URL | 画面本体 | 状態 |
| --- | --- | --- |
| /login | src/screens/auth/LoginPage.tsx | ログイン |
| /student | src/screens/student/StudentHomePage.tsx | 本人の授業一覧 |
| /student/scan | src/screens/student/StudentScanPage.tsx | QR読取・出席保存 |
| /teacher | src/screens/teacher/TeacherHomePage.tsx | 担当授業一覧 |
| /teacher/lessons/[lessonId] | src/screens/teacher/TeacherLessonPage.tsx | QR発行・名簿・終了・確定・訂正 |
| /teacher-projection/[lessonId] | src/screens/teacher/TeacherProjectionPage.tsx | 教室のスクリーンに映すQRと残り時間 |
| /admin | src/screens/admin/AdminHomePage.tsx | 設定手順・管理メニュー |
| /development | src/components/ConnectionCheck.tsx | 開発時のみバック・DBへの接続確認 |
| /student/courses と /student/courses/[courseId] | src/screens/student/StudentCoursesPage.tsx と StudentCoursePage.tsx | 本人の科目・集計・履歴タブ |
| /student/history と /teacher/history | src/components/common/AttendanceHistory.tsx / src/screens/teacher/TeacherHistoryPage.tsx | 期間・科目検索、教員の変更履歴 |
| /admin/students など | src/screens/admin/AdminManager.tsx | 入力確認付きの登録・変更・無効化・期間終了 |
| /admin/seats | src/screens/admin/SeatManager.tsx | 教室配置の新版作成と当日の割当 |

src/appはURLの入口、src/screensは画面本体、src/components/commonは共通部品です。学生用の呼出しはsrc/lib/student-api.ts、教員用はsrc/lib/teacher-api.ts、共通通信はsrc/lib/api.ts、型はsrc/types/attendance.tsにあります。担当専用の見た目を追加するときはCSS Modulesへ分け、globals.cssの共通ルールを広げすぎないでください。

src/lib/api.tsは更新前のCSRF取得、Cookie付き通信、204、共通エラーを扱います。ログインも同じ共通処理を使います。認証情報はlocalStorageへ保存しません。Roleによる画面表示に加え、API側でも権限を確認しています。

## 確認コマンド

```powershell
npm.cmd run lint
npm.cmd run typecheck
npm.cmd run build
```

ブラウザーを使う結合テストは、バックをdevで起動し、未開始の架空授業がある状態で実行します。前のテストで授業を確定した場合はバックを再起動し、新しい検証授業が追加されたことを確認します。

```powershell
npx.cmd playwright install chromium
$qaSecret = Read-Host 'バック起動時に設定した検証用パスワード' -AsSecureString
$env:ATTENDA_DEV_PASSWORD = [System.Net.NetworkCredential]::new('', $qaSecret).Password
npm.cmd run test:e2e
```

Chromeが既に入っている場合は、ブラウザーの追加インストールの代わりに$env:PLAYWRIGHT_CHANNEL='chrome'を指定できます。ポートを変えた場合はPLAYWRIGHT_BASE_URLへフロントのURLを指定します。テストは架空データのローカル環境で実行し、本番のアカウントは使いません。ブラウザーテストの失敗画像等はGitへ追加しません。

QRはブラウザー内で生成し、読取成功・画面離脱・停止操作・画面非表示時にはカメラを止めます。自動テストはQR画像を仮想カメラへ渡して読取を検証します。実機カメラの画角・許可・端末差は結合テスト担当が別途確認します。スマートフォンのカメラ検証にはHTTPSの接続が必要です。PCのlocalhostではカメラを利用できます。

[チームガイド](../attenda-backend/docs/team-guide.md)に各担当の最初の作業、[初回確認](../attenda-backend/docs/first-check.md)に教員と学生を別セッションで試す手順を記載しています。

## 2026年12月2日の追加

要件v1.2の訂正・履歴・集計・管理・座席を接続しました。詳細は[実装範囲](../attenda-backend/docs/completion-guide.md)を参照してください。
管理入力の項目定義はバックの/api/admin/resourcesで取得し、許可した入力だけを保存します。
新規科目を選択した授業編成には科目区分の標準必要率を転記します。確認して保存してください。
登録・変更は入力確認を経て保存し、更新競合時は再取得します。初期パスワードは保存後に消去します。

学校規則は未採用のため、集計は暫定表示です。通常は追加欠課可能数を確認中とします。
開発用の見込みを検算する場合のみバックのdevプロファイルでATTENDA_DEVELOPMENT_FORECAST=trueを指定できます。
正式な受験資格を確定する設定ではありません。予定不足・未決の休講等があれば検算時も見込みはnullです。

依存にはNext.js / eslint-config-next 16.4.6を使用します。更新時はpackage.jsonとpackage-lock.jsonをセットで共有します。
追加テストはtests/e2e/management.spec.tsです。既存2件と合わせて隔離した架空データで確認します。
scripts/qa-performance.mjsは127.0.0.1:13100の専用検証アプリだけに接続します。普段のDBや実学生のデータでは実行しません。
