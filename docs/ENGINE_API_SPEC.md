# Engine API 詳細仕様書

> Project: uefn1/Browser  
> Branch: main  
> Status: 実装前の規範仕様（API v1 proposal）  
> Related: [PROJECT_PLAN.md](PROJECT_PLAN.md) / [TECHNICAL_DESIGN.md](TECHNICAL_DESIGN.md)

## 1. 目的と適用範囲

本書は、JavaScript、HTML、CSS、Layout、Graphics、Network、Image、Media、Font、WebAssembly等の処理エンジンを、共通管理基盤から安全に登録・選択・実行するための契約を定義する。

「共通API」は全エンジンの処理関数を一つに統一するものではない。共通化するのは識別、能力宣言、ライフサイクル、診断、選択、計測であり、実処理APIはドメインごとの型付きインターフェースとする。

## 2. 設計原則

1. エンジン固有型を共通APIの公開シグネチャへ漏らさない。
2. 機能対応は推測せず、バージョン付きCapabilityとして宣言する。
3. 互換性・安全性・利用可能性を性能スコアより先に検証する。
4. すべての非同期処理にキャンセルとタイムアウトの扱いを定義する。
5. 所有権、スレッド、寿命をAPI契約に含める。
6. 計測値には端末・OS・エンジン・ベンチマーク版を紐づける。
7. 実装不能な機能を成功扱いにせず、Unsupportedを返す。
8. 手動固定と自動選択を区別し、フォールバックを隠さない。

## 3. パッケージ境界

論理パッケージ案:

```text
browser.engine.api
  metadata/       EngineDescriptor, EngineVersion, EngineDomain
  capability/    Capability, CapabilitySet, RequirementSet
  lifecycle/     EngineAdapter, EngineState, EngineConfig
  execution/     EngineRequest, EngineResult, CancellationToken
  error/         EngineError, ErrorCode
  metrics/        EngineMetrics, BenchmarkProfile
  selection/     SelectionRequest, SelectionResult, SelectionMode
  domain/js/      JavaScriptEngine
  domain/network/ NetworkEngine
  domain/image/   ImageDecoderEngine
  domain/render/  GraphicsEngine
```

実際の言語・Gradleモジュール構成は既存コードを確認して確定する。上記は責務境界であり、全パッケージを必ず別モジュールにする指定ではない。

## 4. 共通データ契約

### 4.1 EngineDescriptor

必須フィールド:

| Field | 型 | 制約 |
|---|---|---|
| id | String | 小文字英数字・ハイフン、登録後不変 |
| displayName | String | UI表示名 |
| domain | EngineDomain | 対象処理領域 |
| version | EngineVersion | 上流エンジンのバージョン |
| adapterVersion | String | Browser側Adapterの版 |
| capabilities | CapabilitySet | 対応機能と版 |
| supportedAbis | Set<String> | 例: arm64-v8a |
| minAndroidApi | Int | 最小API Level |
| executionModes | Set<ExecutionMode> | JIT / AOT / Interpreter等 |
| constraints | ConstraintSet | メモリ、GPU、OS等の要件 |
| licenseId | String | ライセンス識別子 |
| stability | StabilityLevel | experimental / beta / stable |

Descriptorは不変オブジェクトとする。実行中の状態や直近の性能値をDescriptorへ書き戻さず、別のRuntimeStatusとMetricsとして管理する。

### 4.2 EngineDomain

初期値:
- JAVASCRIPT
- HTML_PARSER
- CSS_PARSER
- STYLE_RESOLVER
- LAYOUT
- GRAPHICS
- NETWORK
- IMAGE_DECODER
- MEDIA
- FONT
- WEBASSEMBLY

CSS ParserとStyle Resolver、Graphics APIとGPU backendなど、異なる責務を同一ドメインへまとめない。

### 4.3 Capability

Capabilityは安定した文字列IDと仕様バージョンを持つ。例:
- js.ecmascript.<edition>
- js.promise
- js.module
- js.bigint
- js.shared_array_buffer
- html.parser.html5
- css.flexbox
- css.grid
- graphics.vulkan
- network.http2
- network.http3
- image.webp
- image.avif

対応の程度（完全、部分、実験的）と既知の制約を併記する。Capability名だけでWeb標準適合を保証しない。適合性テストの結果を別途保持する。

### 4.4 EngineConfig

設定は型付き・検証済みとし、秘密情報を含めない。共通項目:
- targetAbi
- memoryBudgetBytes
- startupTimeoutMs
- executionTimeoutMs
- enableDiagnostics
- workloadProfile
- platformServices

ドメイン固有設定は型付き拡張として渡し、無制限なMap<String, Any>を共通契約の中心にしない。

## 5. ライフサイクル契約

各Adapterは次の状態遷移を守る。

```text
DISCOVERED -> AVAILABLE -> INITIALIZING -> READY
                                  |           |
                                  v           v
                                FAILED      RUNNING
                                              |
                                    +---------+---------+
                                    v                   v
                                  READY              DEGRADED
                                    |                   |
                                    +---------> SHUTTING_DOWN
                                                   |
                                                   v
                                                STOPPED
```

| Operation | 契約 |
|---|---|
| describe() | 初期化前でもDescriptorを返す。副作用を持たない |
| initialize(config) | 冪等性の方針を明示し、タイムアウト可能にする |
| healthCheck() | READY/DEGRADED等の状態と理由を返す |
| shutdown() | 複数回呼び出しても安全な終了処理を目指す |
| reset() | 対応Adapterのみ提供。再初期化可能性を宣言する |

初期化失敗したAdapterは、失敗理由を保持して利用候補から除外する。他エンジンの初期化を巻き込んではならない。

## 6. 実行契約

ドメイン別APIは共通の次の概念を利用する。
- Request ID
- CancellationToken
- Deadline / Timeout
- Navigation IDまたはOwner ID
- ResultまたはEngineError
- 実行時間・メモリ等のMetrics

キャンセルは「即時停止を保証」する意味ではない。処理ごとに cooperative / best-effort / not-supported を宣言する。キャンセル後に遅れて届いた結果は所有者側で破棄できるよう、Request IDを必ず照合する。

## 7. JavaScript API契約

概念インターフェース:

```kotlin
interface JavaScriptEngine : EngineAdapter {
    suspend fun createRuntime(config: JsRuntimeConfig): JsRuntime
}

interface JsRuntime {
    suspend fun createRealm(config: JsRealmConfig): JsRealm
    suspend fun shutdown()
}

interface JsRealm {
    suspend fun evaluate(request: JsEvaluationRequest): JsEvaluationResult
    fun enqueueMicrotaskCheckpoint()
    fun registerHostBinding(binding: HostBinding)
    suspend fun close()
}
```

これは言語非依存の契約例であり、採用言語・実際の同期モデルは実装時に確定する。

必須要件:
- Runtime、Realm、Context、Isolateの所有者と寿命を明確にする。
- 同一RealmのJavaScript実行順序を直列化する。
- Microtask checkpointをブラウザイベントループと連携する。
- タイマー、Promise、イベント、Workerの責務を定義する。
- Host bindingは許可リスト方式とし、Android内部APIを直接公開しない。
- 例外名、メッセージ、スタック情報を共通形式へ変換する。
- 実行時間・ヒープ・Worker数等の制限を設ける。
- 異なるJSエンジン間で関数、クロージャ、ヒープオブジェクトを直接共有しない。

## 8. 他ドメインのAPI契約

### 8.1 NetworkEngine
request(Request) -> ResponseStream。リクエスト優先度、キャンセル、TLS検証、Cookieポリシー、リダイレクト、キャッシュポリシーはブラウザ共通層と整合させる。通信エンジンにWebセキュリティ判断を丸投げしない。

### 8.2 HtmlParserEngine
feed(bytes)、finish()、cancel()を提供するストリーミング解析契約を基本とする。文字コード判定、パーサー停止・再開、エラー回復、スクリプト実行チェックポイントとの連携を明記する。DOM所有権はParserと分離する。

### 8.3 CssParser / StyleResolver
CSS構文解析とカスケード・スタイル解決を別APIにする。入力スタイルシート、DOM/Style Treeのスナップショット、無効化範囲、結果バージョンを明示する。

### 8.4 LayoutEngine
レイアウト入力を不変スナップショットとして受け、寸法・位置・overflow等の結果を返す。DOMの直接変更を行わない。レイアウト結果は入力ツリーの世代番号と対応づける。

### 8.5 GraphicsEngine
DisplayListまたは同等の描画データを受け、フレーム単位でSurfaceへ出力する。GPU backend切り替えはフレーム境界で行い、Surface喪失・コンテキスト喪失をエラーとして返す。

### 8.6 ImageDecoderEngine
入力バイト列、形式、サイズ上限、色空間、出力形式を受ける。展開後サイズを事前・事後に検証し、巨大画像によるメモリ枯渇を防ぐ。

### 8.7 MediaEngine / FontEngine / WebAssemblyEngine
それぞれ再生・デコード、フォントロード・シェーピング、WASMモジュール検証・実行のドメイン専用契約を設ける。汎用EngineAdapterのexecute(ByteArray)に押し込めない。

## 9. 選択API

SelectionRequest:
- domain
- requiredCapabilities
- preferredCapabilities
- workloadProfile
- userMode (AUTO / PINNED)
- pinnedEngineId (PINNED時)
- fallbackPolicy
- currentEngineId
- safeSwitchBoundary

SelectionResult:
- selectedEngineId
- selectedVersion
- reasonCodes
- rejectedCandidates
- measuredProfileId
- fallbackApplied
- requiresRecreation

候補選択は次の順序:
1. ドメイン一致
2. ABI / Android API / ハードウェア条件
3. 必須Capability
4. 安定性・障害状態
5. PINNED指定またはAUTO評価
6. 切り替えコスト・安全境界
7. 選択理由をログへ保存

スコアの未測定値を最良値として扱わない。互換性ゲートを性能スコアで覆さない。

## 10. エラーコード

| Code | 意味 |
|---|---|
| ENGINE_NOT_FOUND | 登録なし |
| UNSUPPORTED_CAPABILITY | 必須機能なし |
| PLATFORM_UNSUPPORTED | ABI / OS非対応 |
| INITIALIZATION_FAILED | 初期化失敗 |
| EXECUTION_FAILED | 実行失敗 |
| EXECUTION_TIMEOUT | 時間超過 |
| CANCELLED | キャンセル |
| RESOURCE_LIMIT | メモリ等の上限 |
| ENGINE_UNAVAILABLE | 障害・クールダウン |
| INVALID_STATE | 不正な状態での呼び出し |
| SURFACE_LOST | 描画Surface喪失 |
| SECURITY_POLICY_BLOCKED | セキュリティポリシー拒否 |

エラーにはdomain、engineId、requestId、recoverability、cause（機密情報を除去したもの）を含める。

## 11. 並行性・所有権

- Adapterごとにthread-safetyを宣言する。
- JS Realmは単一の論理実行キューを持つ。
- 共有データは不変スナップショットまたは明示的な同期機構で受け渡す。
- JNI Global Reference、ネイティブポインター、バッファの所有者を一意にする。
- close後のオブジェクト呼び出しはINVALID_STATEとする。
- Navigation ID / generation IDの不一致結果は破棄する。
- スレッドをまたぐコールバックの実行先を契約に含める。

## 12. ベンチマークAPI

各測定レコードは以下を保持する:
- device fingerprint（個人識別情報を含めない）
- Android API / ABI / SoCクラス
- engineId / version / adapterVersion / build flags
- benchmark suite version / case ID
- cold / warm、warmup count、sample count
- median、p90、variance、peak memory
- 温度・電源・負荷など測定環境
- 成功数、失敗数、タイムアウト数

同一Webページを複数エンジンで同時実行して本番スクリプトを重複実行しない。副作用のない合成テストと隔離されたページテストを使用する。

## 13. テスト要件と受け入れ基準

| Test | 合格条件 |
|---|---|
| Registry | 重複IDを拒否し、登録順に依存しない |
| Capability filter | 必須機能不足候補を確実に除外 |
| Lifecycle | 不正遷移・二重初期化を検出 |
| Cancellation | 古いNavigation結果が画面に反映されない |
| Timeout | タイムアウト後に状態と資源が適切に処理される |
| Fallback | フォールバック理由が記録・表示される |
| Ownership | close後の呼び出し・二重解放を検出 |
| Benchmark | 端末・版・テスト条件が紐づく |
| Security | Host bindingが許可リスト外のAPIを公開しない |
| Domain adapter | 各領域の契約テストを通過する |

## 14. 実装順序

1. EngineDescriptor / Capability / Error / Stateの型定義
2. RegistryとFake Adapter
3. LifecycleとEngineManager
4. SelectionRequest / SelectionResultとPINNED/AUTO
5. Metricsとベンチマーク保存
6. JavaScriptEngine契約とV8 Adapter
7. 他ドメインの型付きAdapterを順次追加
8. 実機計測と自動選択の調整

## 15. 未確定事項・検証ゲート

- Kotlin / Java / C++間の最終API境界
- 非同期APIの採用方式（coroutine / executor / future）
- Capability IDと適合性テストスイートの正式版
- プロセス分離の適用範囲
- Android API Levelの最小値
- JIT利用可否と配布条件
- 各候補エンジンのライセンス・ビルド条件

これらは実際のリポジトリ構成、Androidターゲット、ビルド環境、上流エンジンの公式仕様を確認して確定する。未検証事項を実装済みとして扱わない。
