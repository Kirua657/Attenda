# 実装済みAPI

APIのIDは文字列、日時はオフセット付きISO形式、表示は日本時間です。GETの応答はキャッシュせず、本人情報とQRトークンをログへ出しません。

| メソッド | パス | 権限と応答 |
| --- | --- | --- |
| GET | /api/health | 未ログイン可。status=ok, db=1 |
| GET | /api/auth/csrf | 未ログイン可。token, headerName |
| POST | /api/auth/login | form形式のloginId,password。成功200、失敗401 |
| GET | /api/auth/me | userId,displayName,role,studentId,teacherId |
| POST | /api/auth/logout | 成功204 |
| GET | /api/student/lessons?date=YYYY-MM-DD | 本人の当日の授業。items配列 |
| POST | /api/student/attendances | 本文qrTokenのみ。成功201 |
| GET | /api/teacher/lessons?date=YYYY-MM-DD | 担当教員の授業。管理者は全対象。items配列 |
| GET | /api/teacher/lessons/{id}/roster | 担当教員または管理者。lesson、items、revision |
| POST | /api/teacher/lessons/{id}/open | 初回開始またはOPEN中のQR再発行 |
| POST | /api/teacher/lessons/{id}/qr/current | 受付中のQR取得と15秒経過後の自動更新 |
| POST | /api/teacher/attendances/{id}/verify | 要確認の登録を理由付きで確認済みにする |
| POST | /api/teacher/lessons/{id}/close | OPENからCLOSEDへ。lessonとitems |
| POST | /api/teacher/lessons/{id}/finalize | 現在の名簿のrevisionが必須。CLOSEDからFINALIZEDへ |
| GET | /api/teacher/lessons/unfinished | 有効な開講授業のうち、受付終了済みまたは終了時刻を過ぎた未確定分。休講を除く |
| POST | /api/teacher/lessons/{id}/record-past | 事後入力。reason必須、240文字以内。終了時刻を過ぎた未開始分をQRなしでCLOSEDへ |
| GET | /api/teacher/attendances/export | format=xlsx または csv。courseId、from、untilは任意。担当分、管理者は全件。上限3万行 |
| POST | /api/student/attendances/{id}/requests | 本人の確定分のみ。version、reason必須。同じ記録の未処理申請は1件 |
| GET | /api/teacher/correction-requests | 担当分の未処理申請。管理者は全件。lessonIdで絞り込み可 |
| POST | /api/teacher/correction-requests/{id}/resolve | 申請IDを指定。decision、version、response必須。更新後の名簿を返す |
| PATCH | /api/teacher/attendances/{id} | 理由付き訂正。lessonとitems |
| GET | /api/admin/overview | 管理者のみ。studentCount,courseCount,lessonCount |

date省略時は日本時間の今日です。授業の共通項目はフロントのsrc/types/attendance.tsとバックのAttendanceDtos.Lessonを参照します。学生用の一覧に他学生の名前や出席は含めません。

## 名簿・座席の更新と訂正申請

確定時は名簿、座席保存時は座席取得結果のrevisionをそのまま送ります。取得後に内容が変われば409 STALE_ROSTERまたはSTALE_SEATSになります。再取得して変更点を確認し、再送してください。無効な開講授業では受付開始と事後入力はできません。

申請理由と回答は各1000文字以内です。APPROVEDには通常の訂正と同じ区分と遅刻・早退フラグ、必要な退出時刻や備考を送ります。回答は訂正理由を兼ねます。承認と記録変更は同時に保存します。RETURNEDでは出席記録は変更しません。学生の履歴には最新のrequestState、requestReason、requestResponseを返します。出席簿に備考・申請理由・回答は含みません。

## CSRFとログイン

更新前にGET /api/auth/csrfからtokenとheaderNameを取得し、そのヘッダーでPOST/PATCHを送ります。Cookieも毎回送信します。ログイン成功とログアウトでCSRFが更新されるため、フロントの共通関数は更新要求ごとに取り直します。JWTやlocalStorageによる認証へ変更しません。

同じ接続元・ログインIDに対して、60秒間に5回失敗すると次の試行は429になります。Retry-Afterは秒数です。成功時に解除します。単一サーバーのメモリ内で管理します。

## 受付開始

日本時間の授業当日から受付でき、授業終了時刻でQRは失効します。終了後は約5秒間隔の処理で受付終了に移します。未登録者の欠課への変更は教員の確定時だけです。NOT_CHECKED が残る間は確定時に409 CHECK_PENDINGを返します。本人確認待ちの確定は従来どおり可能です。

初回はexpiresInSeconds（15～300、必須）、attendanceBaseAt、lateAfterAt、reasonを指定し、absentAfterAtは任意です。遅刻境界は基準時刻以降かつ授業終了より前にします。早退の境界は基準時刻から30分で計算します。旧クライアントの初回earlyLeaveBeforeAtを受理しても境界は上書きされません。

開始時に基準・設定理由・設定者・サーバー時刻を同時保存し、対象学生のPENDING行を作ります。QRの応答はlessonId,attendanceState,qrPayload,expiresAt,validForMs,refreshAfterMsです。時刻の判定にはサーバー時刻を使います。QRの元値はレスポンスと表示用のメモリーにのみ置き、DBには照合用ハッシュと表示復元用の値を保存します。

教員画面は20秒有効のQRを要求し、`refreshAfterMs`後に現在のQRを取得します。同じ更新枠では別タブやページ再読込でも同じ値です。自動更新後は古いQRも元の期限まで、かつ最大5秒有効です。手動再発行ではexpiresInSecondsだけを送り、基準項目を送ると409 RULE_LOCKEDです。手動再発行や受付終了で古いQRはすべて失効します。

名簿の各学生には、QR受付を検査した場合に`verification`を返します。未検査はNOT_CHECKED、判定材料なしはUNAVAILABLE、検知なしはCLEAR、要確認はREVIEW_REQUIRED、教員確認済みはVERIFIEDです。担当教員または管理者が`verify`へ`reason`を送り、確認者・日時・理由を記録します。確認操作による出席状態・初回登録時刻の変更はありません。

## 出席登録と訂正

登録成功時は科目名subjectName、時限periodNoも返します。初回時刻のあるPENDINGは教員確認中です。授業一覧ではawaitingTeacherをtrueとして、再登録は409 TEACHER_REVIEWを返します。

登録者のIDはセッションから決めます。qrTokenが有効で、授業がOPENかつ本人がその日の対象者であることを確認します。期限はopenedAt <= 現在 < expiresAtです。登録時刻はロック取得後にサーバーのClockから採時します。同じ学生・授業は一度だけ登録できます。

訂正はstatusCode,isLate,isEarlyLeave,leftAt,remarks,reason,versionを送ります。区分はPENDING/PRESENT/ABSENT/APPROVED_ABSENCE。SPECIAL_ABSENCE（特別欠席）は新しく設定できず、すでに特別欠席の記録を保ったまま直す場合だけ指定できます。学生の申請の種類はCORRECTION/APPROVED_ABSENCEで、以前に出された特別欠席の申請は差し戻しのみです。FINALIZEDへのPENDING指定は禁止です。早退trueではleftAt必須です。遅刻・早退はPRESENTでのみ設定します。registeredAtキーを含む変更はnullでも400 REGISTERED_AT_IMMUTABLEです。leftAtは基準時刻から授業終了までの確認済み時刻とし、QR由来の場合のみregisteredAt以降も必要です。事後の初回手動登録は操作時刻を保存し、本人の到着・退出の補足はremarksへ記録します。出席更新とattendance_historiesへの変更前後・理由・操作者・日時の追加は同じトランザクションです。

## 共通エラー

基本形式はcode,message,fieldErrorsです。400は入力不正、401は未ログイン・利用停止、403は権限/CSRF/対象外、404は対象なし、409は状態や更新の競合、410はQR失効・期限切れです。

代表コードはINVALID_INPUT、UNAUTHENTICATED、ACCOUNT_DISABLED、FORBIDDEN_OR_CSRF、NOT_ELIGIBLE、ALREADY_REGISTERED、ATTENDANCE_CLOSED、QR_EXPIRED、RULE_LOCKED、STALE_VERSION、REGISTERED_AT_IMMUTABLEです。更新を自動で再送せず、画面を再取得して保存結果を確認します。

履歴・集計・座席・管理CRUDは下記の追加APIを使用します。

認証とCSRFの実装は[Spring Securityの公式資料](https://docs.spring.io/spring-security/reference/servlet/exploits/csrf.html)を参照しています。

## 追加API v1.2（2026-12-02）

| メソッド | パス | 内容 |
| --- | --- | --- |
| GET | /api/student/courses | 本人の対象科目、学期、担当、クラス。items |
| GET | /api/student/courses/{courseId}/summary | 本人の科目別集計 |
| GET | /api/student/attendances | 本人の履歴。courseId,from,until,page,pageSizeで検索 |
| GET | /api/teacher/courses | 主担当の科目。管理者は全対象 |
| GET | /api/teacher/courses/{courseId}/students | 科目の対象学生 |
| GET | /api/teacher/courses/{courseId}/students/{studentId}/summary | 担当科目内の学生集計 |
| GET | /api/teacher/attendances | 担当授業の履歴。courseId,studentId,from,until,page,pageSize |
| GET | /api/teacher/attendances/{attendanceId}/history | 変更前後、理由、変更者、日時。items |
| GET | /api/teacher/lessons/{lessonId}/seats | 当日の配置版、座席、対象学生、未割当 |
| GET | /api/admin/resources | 管理入力の許可項目・型・参照先・数値境界 |
| GET/POST | /api/admin/{resource} | 一覧・新規登録。作成は201 |
| GET/PATCH | /api/admin/{resource}/{id} | 取得・部分更新 |
| POST | /api/admin/course-students/from-class | クラスから一括追加。既存指定を保持。added,skipped |
| GET/POST | /api/admin/classrooms/{id}/layouts | 配置版一覧・行列から新版作成 |
| GET | /api/admin/lessons/{id}/seats | 管理者の当日座席確認 |
| PUT | /api/admin/lessons/{id}/seat-assignments | revisionとitems（studentId、seatIdの配列）で集合を置換。開始前だけ |

管理resourceはstudents,teachers,classes,academic-terms,subject-types,subjects,courses,periods,timetables,class-memberships,course-students,classrooms,lessonsに限定します。
一覧はitems,total,page,pageSize。pageは1から、pageSizeは1〜200、qは100文字以下です。studentsは classId（クラスID、または所属なしは none）で今日時点の所属クラスに、class-membershipsは classId（クラスID）でそのクラスの所属（期間に関係なく、出席番号順）に絞り込めます。学生の行には currentClassId・currentClassName・currentAttendanceNo が付きます。from/until検索は両端の日付を含みます。
保存項目と表示名は/api/admin/resourcesを契約の正本とします。IDは文字列、件数・時限・配置版は数値です。
管理更新はGETで返ったetagをPATCHに指定し、不一致は409 STALE_VERSIONです。任意のテーブルや列名は指定できません。
教員の作成時のpasswordは12文字以上・UTF-8で72バイト以内。学生はpasswordを指定できず、サーバーが初期パスワード（英字と数字の12文字、0/O・1/l/Iを除く）を作り、作成の応答の initialPassword で1回だけ返します。passwordHashや入力passwordは保存応答と一覧へ含めません。
物理削除は提供しません。アカウント等はisActive=false、期間データはvalidUntilで終了します。

### 集計の応答

currentRateは確定HELD分の卒研版の現在率です。分母0はnullです。計算の前提はforecastAssumptionsに含めます。
rawAbsentCountは早退による欠課を含みます。lateEquivalentCountは通常の遅刻と遅刻扱いの早退を同一時限1回まで合算した値です。lateRemainderはその合計の端数です。earlyLeaveCountは早退の記録数、earlyLeaveAbsenceCountはそのうち欠課扱いの時限数です。互換用のearlyLeaveRemainderは0です。
remainingFullAbsencesはmin(R,max(0,Q))です。予定が全件そろい、休講・補講・対象期間・過去の確定に未決がなければ卒研版の見込みを返します。ATTENDA_DEVELOPMENT_FORECAST=falseを指定すると非表示になります。
eligibilityは常にNOT_FINALIZEDです。詳しい計算条件は[卒研版の出席判定と集計](attendance-rules.md)にあります。

### 追加の保護とエラー

RULE_LOCKED、ROSTER_LOCKED、MEMBERSHIP_LOCKED、SEATS_LOCKED、SEAT_DUPLICATE、MAKEUP_DUPLICATE、MAKEUP_LINKED、MEMBERSHIP_OVERLAP、COURSE_OPENを返します。
基本は409、通常の必須・形式・期間・参照先は400、未ログイン401、権限403、存在しない対象404です。
初回openは対象授業日の日本時間内でbase<=late<end、早退境界はbase以上end以下。再発行では期限以外のキーをnullで含めてもRULE_LOCKEDです。

## アカウントと一括登録

- POST /api/admin/{resource}/import は管理者専用です。students、teachers、lessons のいずれかを指定します。フロントでCSVを解析し、ヘッダーを除いた文字列の二次元配列を1〜100件送ります。全件を同一トランザクションで作成し、added を返します。列は各画面のひな形順です。学生は「学籍番号,氏名,ログインID,在籍状態」で、応答の accounts に学籍番号・氏名・ログインID・initialPassword を1回だけ返します。
- GET /api/auth/me の passwordChangeRequired が true の間は、本人情報取得、変更、ログアウト以外の業務操作ができません。
- POST /api/auth/password は currentPassword と newPassword を受け取ります。成功後は全セッションが無効になります。
- POST /api/admin/users/{id}/reset-password は有効な学生・教員のユーザーID、本文に loginId と管理者本人の currentPassword が必要です。temporaryPassword を返し、期限は発行から24時間です。応答をログに残さないでください。

## 要注意の学生と座席（2026-12-14 追加）

- GET /api/teacher/attendance-alerts：あと2回以内の欠課で出席不足になる学生と、すでに不足している学生。管理者は全授業、教員は担当授業。有効な授業編成と今日時点の履修者が対象で、確定済みの出席で計算します（予定時限数が未確定の授業は除外）。items は courseId,courseCode,subjectName,className,studentId,studentNo,displayName,absenceLimit,convertedAbsentCount,remainingAbsences（上限−換算欠課。0なら次の欠課で不足、負は不足）,shortage,currentRate,forecastState。margin は判定の境目（1）。
- GET /api/student/attendance-alerts：学生本人の履修授業について同じ内容。
- PUT /api/teacher/lessons/{id}/seat-assignments：担当教員による開始前の座席割当（管理者用 /api/admin/... と同じ内容）。開始後は SEATS_LOCKED。
- GET /api/teacher/lessons/{id}/seat-sources：配置をコピーできる授業。教員は自分の担当授業だけ。
- POST /api/teacher/lessons/{id}/seat-moves：受付開始後の席の移動。studentId,seatId,reason（任意・200文字以内）。出席記録は変えずに席だけを移し、移動先に別の学生がいれば入れ替えます。使わない席にしていた席へ移すとその指定を外します。履歴は座席の取得結果の moves に入ります。開始前は NOT_STARTED（409）。

## 担任クラスの出席（2026-12-16 追加・閲覧のみ）

- 担任は `classes.homeroom_teacher_id`（1クラス1人）。管理者がクラス管理の「担任」で設定します。担任の教員はそのクラスの学生の出席を全科目分見られますが、訂正はできません。管理者は全クラスを見られます。
- GET /api/teacher/homeroom：classes（教員は自分が担任の有効なクラス、管理者は有効な全クラス）、terms（学期）、defaultTermId（今日を含む学期）。classes が空の教員には画面のメニューを出しません。
- GET /api/teacher/homeroom/classes/{classId}?termId=：学期中に所属していた学生ごとの出席日数。items は studentId,attendanceNo,studentNo,displayName,studentState と、下の出席日数の項目。担任でないクラスは403、termId なしは400。
- GET /api/teacher/homeroom/students/{studentId}?termId=：student、term、days（出席日数）、courses（学期の履修科目ごとの集計：確定コマ・出席・欠課・遅刻・早退・公認欠席・換算欠課・欠課の上限・残り・出席率）、lessons（カレンダー用。授業日・時限・科目・statusCode・effectiveStatus（30分未満の早退は ABSENT）・遅刻・早退・確定状態）。学期中にその学生が担任のクラスに所属していなければ403。
- 出席日数の項目：lessonDays（確定済みの授業があった日数）,absenceDays,attendanceDays（lessonDays−absenceDays）,points（0.1単位の整数）,remainderPoints,absentPeriods,lateCount,earlyLeaveCount,approvedAbsencePeriods,pendingPeriods。計算は出席判定と集計の「担任向けの出席日数」を参照。
