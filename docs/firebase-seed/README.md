# HomePaper Municipality Seed Data & Firestore Rules

## 対象リソース（厳守）

- **Firebase プロジェクト ID**: `aistudio-517801`
- **Firestore データベース ID**: `homepaper-municipalities`（`asia-northeast1` / Standard / 本番環境モード）
- **対象外（絶対に触れない）**: LinkPlan 用データベース `ai-studio-android-omnisync-0f259e18-739d-44fb-b753-9f2f65692847` および `(default)` データベース

> **重要（試作輸送路の設計について）**
> 本試作では Hosting へ静的パックをデプロイできない前提のため、HomePaper 専用 Firestore（`homepaper-municipalities`）の読み取り専用ドキュメントへパック JSON 文字列（`payloadJson`）を配置しています。
> アプリ側は `MunicipalityPackSource` インターフェースで抽象化されており、本番化時に Firebase Hosting や別プロジェクトの静的 JSON 配信へ容易に差し替えられます。

## 同梱ファイル

- `firestore.rules` : `homepaper-municipalities` 専用セキュリティルール（`municipalityCatalog` は `get, list` 公開、`municipalityPacks` は `get` のみ公開・`list` 禁止、`municipalitySourceCatalogPrefectures` は `get, list` 公開、全クライアント書き込み禁止）
- `catalog/fictional-hoshizora.json` : 架空自治体「星空市【架空・形式検証用】」の目録ドキュメント（本番 Firestore 投入済みドキュメントと同期済み）
- `packs/fictional-hoshizora.json` : 架空自治体「星空市【架空・形式検証用】」のパックドキュメント（`schemaVersion = 2` コンパクト形式、3地区、weekly / monthlyNth / monthlyLast / suspended / moved を網羅）
- `catalog/23206-kasugai.json` : 実在自治体「愛知県春日井市」の目録ドキュメント（`areaCount = 17`、本番 Firestore 投入済み `packHash` と同期済み）
- `packs/23206-kasugai.json` : 実在自治体「愛知県春日井市」のパックドキュメント（`schemaVersion = 2` コンパクト形式、17地区集約、`payloadJson` 7,077文字、`packHash = sha256:6b1de9499f3021b3e38ceadc100b4ac0659ee4847d05f439bcf11bd863567d28`、本番 Firestore 投入済みドキュメントと同期済み）
- `seed-bundle.json` : 上記 2 自治体分の目録・パックをまとめた一括投入用バンドル
- `seed_firestore.mjs` : `firebase-admin` または Google Cloud ADC で `homepaper-municipalities` にのみ投入・読み戻し検証を行うスクリプト

## 全国公式出典カタログ（`municipalitySourceCatalogPrefectures`）

- Firestore DB `homepaper-municipalities` の `municipalitySourceCatalogPrefectures` コレクションには、`manifest` と都道府県シャード `01`〜`47` の計48ドキュメント（全国1,741自治体）が公開読み取り専用で配置されています。
- アプリは最初に `manifest` のみを取得して47都道府県一覧・全体集計を表示し、ユーザーが選択した都道府県シャード（`01`〜`47`）だけを都度取得して `payloadJson` 原文（UTF-8）の SHA-256 を `sha256` フィールド（および manifest の都道府県 `sha256`）と検証した上で端末内 Room へキャッシュします。
- 全国カタログの自治体コード `232068`（愛知県春日井市）は、`municipalityCatalog` / `municipalityPacks` の `23206-kasugai` に明示マッピングされます。未変換自治体は「出典カタログのみ・収集日パック未変換」として表示され、公式出典URL・OCR登録・手入力登録へ案内します。
- 架空自治体 `fictional-hoshizora` は1,741自治体には混ぜず、デモ（架空データ）枠として明確に分離表示します。

## schemaVersion 2 コンパクト形式と正規化ハッシュ仕様

- **正規化JSONハッシュ（`packHash`）**: `payloadJson` をJSON解析し、オブジェクトキーを再帰的に昇順ソート・配列順は保持・空白なしで再直列化したUTF-8文字列の SHA-256 に `sha256:` 接頭辞を付与した値。`municipalityCatalog` と `municipalityPacks` の `packHash` を一致させ、**`payloadJson` 内部には `packHash` を含めない**。キー順やインデント・改行の差だけでは不一致にならず、値が1つでも異なると不一致になる。
- **コンパクト構造**:
  - `schemaVersion`: `2`
  - `categories`: 分類名配列（ルール・例外から 0 始まりインデックスで参照。例外の `-1` は全分類 `*`）
  - `areas`: `[areaId, areaName, aliases, rules, exceptions]` の位置配列
  - `rules` 要素: `[catIdx, kindCode, weekdays, nth, note?]`
    - `kindCode`: `0=weekly`, `1=monthlyNth`, `2=monthlyLast`
    - `weekdays`: ISO-8601 数値コード `1=MON, 2=TUE, 3=WED, 4=THU, 5=FRI, 6=SAT, 7=SUN`
    - `nth`: `weekly` / `monthlyLast` は `[]`、`monthlyNth` は `[1..5]`
    - `note`: 省略可能（公式記載表記や時間目安など意味情報のみ保持）
  - `exceptions` 要素: `[date, catIdx, actionCode, movedToDate?, note?]`
    - `actionCode`: `0=suspended`, `1=moved`
    - `note`: 省略時はアプリ側で自動生成（`自治体休止日` / `自治体振替日`）

## 1. Security Rules の適用（Firebase Console 推奨）

1. Firebase Console でプロジェクト `aistudio-517801` を開く
2. **Firestore Database** でデータベース **`homepaper-municipalities`** を選択する（LinkPlan 用データベースではないことを必ず確認）
3. **ルール** タブに `docs/firebase-seed/firestore.rules` の内容を貼り付けて **公開** する

## 2. ドキュメント投入（`homepaper-municipalities` のみ）

Firebase Console または管理権限のあるローカル端末から、以下のコレクション・ドキュメント ID に JSON を投入します。

| コレクション | ドキュメント ID | 投入ファイル |
|---|---|---|
| `municipalityCatalog` | `fictional-hoshizora` | `docs/firebase-seed/catalog/fictional-hoshizora.json` |
| `municipalityCatalog` | `23206-kasugai` | `docs/firebase-seed/catalog/23206-kasugai.json` |
| `municipalityPacks` | `fictional-hoshizora` | `docs/firebase-seed/packs/fictional-hoshizora.json` |
| `municipalityPacks` | `23206-kasugai` | `docs/firebase-seed/packs/23206-kasugai.json` |

### Node.js（firebase-admin）で一括投入・読み戻し検証する場合

```bash
# 事前に GOOGLE_APPLICATION_CREDENTIALS 等で aistudio-517801 の権限を設定
node docs/firebase-seed/seed_firestore.mjs
```

## 3. 公開読み取り・権限チェック（curl）

Rules 適用・投入後、以下で挙動を確認できます。

```bash
# 1) 目録一覧（200 OK になること）
curl -sS "https://firestore.googleapis.com/v1/projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalityCatalog"

# 2) 個別パック get（200 OK になること）
curl -sS "https://firestore.googleapis.com/v1/projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalityPacks/23206-kasugai"

# 3) パック一覧 list（403 PERMISSION_DENIED で拒否されること）
curl -i -sS "https://firestore.googleapis.com/v1/projects/aistudio-517801/databases/homepaper-municipalities/documents/municipalityPacks"
```
