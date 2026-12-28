# HomePaper

家庭向けの紙のお知らせ（自治体のゴミ収集日など）を管理する Android アプリです。お知らせを撮影してOCRで取り込み、確認したルールをスケジュール化して通知します。

## 主な機能

- 固定の登録ボード（入口は3つ：撮る／テキストで書く／自治体データ）
- 自治体データパックの取り込み
- 収集の休止・振替をテキストで登録
- ホーム画面ウィジェット「今日のごみ」
- 端末内OCR（ML Kit）
- Google Drive appdata へのバックアップ

## 技術構成

- Kotlin / Jetpack Compose
- ML Kit 端末内OCR
- Room
- Jetpack Glance

## 現在の状態

- versionCode 12（versionName "12.0"）、パッケージ： `app.homepaper.prototype`
- 実機での動作確認済み。個人ライブラリには公開済みで、Google Play 公開は準備中

## リポジトリ構成

- `app/` — Android アプリ本体
- `docs/firebase-seed/` — Firebase 用シードデータ
- `public/` — 静的アセット
- `metadata.json` — Google AI Studio 由来のプロジェクトメタデータ
