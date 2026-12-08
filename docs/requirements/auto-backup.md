# 自動バックアップ（Android 版）

モック: `docs/reference/mock-auto-backup.html`

## 目的
- 長く使う人の書き出し忘れを防ぐため、`INTERNET` 権限なし・F-Droid 互換を保ったまま、ユーザーが選んだ端末フォルダへ毎日自動で JSON バックアップを書き出せるようにする。

## できること
- 設定画面の「バックアップ」カードから、自動バックアップをオン／オフできる（初期状態はオフ）
- オンにするときに Android 標準のフォルダ選択（SAF `ACTION_OPEN_DOCUMENT_TREE`）で保存先フォルダを1回選ぶ
- 毎日1回（深夜 3:00 頃）、前回保存から記録が変わった日だけ、月別ファイル（`watakush1goto-auto-YYYY-MM.json`）へ上書き保存する
  - 同じ月のあいだは1ファイルを上書きし、月が変わると新しいファイルを作る（年間12ファイルで増えすぎず、前月分が残るため上書き破損リスクを下げられる）
- アプリ起動時に前回保存から24時間以上経っていて記録が変わっている場合も自動で補完する
- 設定画面で保存先フォルダ名・最終保存日時・件数を確認でき、「変更」でフォルダ変更、「今すぐ」で即時書き出しができる
- フォルダ削除や権限切れで失敗したときは、設定画面のカード内に理由を表示して再選択を促す
- Google ドライブ等へ同期したい場合は、ユーザーが選んだフォルダを外部の同期アプリ（Autosync for Google Drive / FolderSync / Syncthing 等）で同期する

## 今回つくらないもの
- アプリ内からの Google Drive API 直接連携・OAuth ログイン（`INTERNET` 権限追加と Play Services 依存・審査を避けるため）
- 古い月別ファイルの自動削除（1ファイル数十 KB で年 12 ファイルのため残す）
- バックアップ成功／失敗時のプッシュ通知（圧をかけない方針。設定画面で確認する）
- 書き出し時刻の細かい設定 UI（深夜 3:00 固定＋「今すぐ」ボタン）

## 使う既存の仕組み
- `app/src/main/java/app/shinsatsunote/data/Backup.kt`：`BackupData.toJson()`（手動バックアップと完全互換）
- `app/src/main/java/app/shinsatsunote/data/Repository.kt`：`Repository.snapshot()`
- `app/src/main/java/app/shinsatsunote/data/Settings.kt`：`AppSettings` / `SettingsRepository`（DataStore）
- `app/src/main/java/app/shinsatsunote/data/Reminder.kt`：`nextTriggerMillis()`（毎日同時刻の次回発火時刻計算）
- `app/src/main/java/app/shinsatsunote/ui/screens/SettingsScreen.kt`：「バックアップ」カード

## 使う技術
- Android Storage Access Framework（`ActivityResultContracts.OpenDocumentTree`・`DocumentsContract`・`takePersistableUriPermission`）：追加ライブラリ不要（確認日 2026-11-27、出典 https://developer.android.com/training/data-storage/shared/documents-files ）
- `AlarmManager.setAndAllowWhileIdle`（標準 API）：追加ライブラリ不要

## データ
- DataStore（`Settings.kt`）に以下を追加：
  - `autoBackupOn`（Boolean, 初期 `false`）
  - `autoBackupTreeUri`（String, 初期 `""`）
  - `autoBackupFolderLabel`（String, 初期 `""`）
  - `autoBackupLastAt`（Long, 初期 `0L`）
  - `autoBackupLastCount`（Int, 初期 `0`）
  - `autoBackupLastHash`（String, 初期 `""` — `exportedAt = 0L` で生成した JSON の SHA-256）
  - `autoBackupLastError`（String, 初期 `""`）
- いつ変わるか：
  - オンにしてフォルダ選択完了：`autoBackupOn = true`、URI と表示名を保存し、初回書き出しを即時実行
  - 自動実行／「今すぐ」成功：`autoBackupLastAt`・`autoBackupLastCount`・`autoBackupLastHash` を更新、`autoBackupLastError = ""`
  - 自動実行／「今すぐ」失敗：`autoBackupLastError` に理由を保存（前回の成功日時・ハッシュは維持）
  - 記録が変わっていない日の自動実行：ハッシュ一致のため何も書き込まず、翌日アラームだけ再予約
  - オフにしたとき：`autoBackupOn = false`・アラーム解除（URI は保持し、再オン時に使い回せる）
