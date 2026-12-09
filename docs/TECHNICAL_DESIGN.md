# Android Browser 技術設計書

> **対象リポジトリ:** `uefn1/Browser`  
> **関連企画書:** [PROJECT_PLAN.md](./PROJECT_PLAN.md)  
> **対象プラットフォーム:** Android / 初期ABI: `arm64-v8a`  
> **文書ステータス:** 初期技術設計（実装・検証に応じて改訂する）

## 1. 目的と設計原則

本書は、Android向けマルチエンジンブラウザの実装構造、モジュール境界、データフロー、スレッドモデル、エンジン選択、障害処理、テスト方針を定義する。

### 1.1 設計原則

- ブラウザ本体は、特定のエンジン実装に直接依存しない。
- エンジン固有APIはAdapter内に閉じ込める。
- 共通化するのはライフサイクル、能力情報、計測、選択、エラー契約であり、異なるエンジンの内部APIを無理に同一化しない。
- 機能互換性を満たさないエンジンは、性能が高くても候補から除外する。
- エンジンの選択結果、バージョン、選択理由を診断可能にする。
- 既定では安全・安定性を優先し、実測データがない場合に性能値を捏造しない。
- ページの意味論・Web標準で定められた実行順序を守る。
- ネイティブエンジンのクラッシュやタイムアウトを検知し、可能な範囲で影響を局所化する。

## 2. システムコンテキスト

```mermaid
flowchart LR
    User[ユーザー] --> UI[Android UI]
    UI --> App[Browser Application]
    App --> Core[Browser Core]
    Core --> Manager[Engine Manager]
    Manager --> Adapters[Engine Adapters]
    Adapters --> Engines[Native / Managed Engines]
    Core --> Storage[Browser Storage]
    Core --> Network[Network Services]
    Core --> Android[Android Platform APIs]
    Engines --> Android
    Core --> Renderer[Rendering Pipeline]
    Renderer --> Surface[Android Surface]
```

### 2.1 責務境界

| レイヤー | 責務 | 依存してよい対象 |
|---|---|---|
| UI | アドレスバー、タブ、設定、進捗表示 | Browser Facade |
| Browser Core | ページ、ナビゲーション、DOM/イベント統合 | 共通インターフェース |
| Engine Manager | 登録、選択、起動、停止、状態管理 | Adapter契約 |
| Adapter | エンジン固有APIと共通契約の変換 | 対応するエンジンSDK |
| Engine | JS実行、解析、描画等の個別処理 | OS / ネイティブ依存 |
| Platform | スレッド、ストレージ、Surface、メディア等 | Android API |

UIからV8やSpiderMonkeyなどのエンジン固有クラスを直接呼び出してはならない。

## 3. 論理モジュール構成

以下は初期の論理分割であり、実際のGradleモジュール分割は依存関係とビルド時間を確認して確定する。

```text
Browser/
├── app/                         # Android Application / UI
├── browser-core/                # Browser facade, tabs, navigation
├── engine-api/                  # 共通契約・型定義
├── engine-manager/              # Registry, Selector, Lifecycle
├── engine-benchmark/             # ベンチマーク・端末別プロファイル
├── engine-js-v8/                 # V8 adapter / JNI / native build
├── engine-js-jsc/                # JavaScriptCore adapter（後続）
├── engine-js-spidermonkey/        # SpiderMonkey adapter（後続）
├── html-dom/                     # HTML parser / DOM integration
├── css-style/                    # CSS parser / style calculation
├── layout/                       # Layout tree / layout algorithms
├── graphics/                     # Display list / compositor
├── network/                      # HTTP, TLS, cache, cookies
├── resources/                    # Image, font, media resources
├── task-scheduler/               # Task queues / priorities
├── platform-android/              # Android-specific services
├── test-support/                  # Fixtures / fake engines / test helpers
└── docs/
```

### 3.1 依存方向

- `app` → `browser-core` → `engine-api`
- `engine-manager` → `engine-api`
- 各 `engine-*` Adapter → `engine-api` と対象エンジン
- `browser-core` は個別の `engine-js-v8` 等に直接依存しない。起動時の登録機構を介してAdapterを追加する。
- 個別エンジンの型を共通APIの公開シグネチャへ漏らさない。
- 共通モジュールからAndroid UIクラスへの依存を避ける。

## 4. 共通エンジンAPI

エンジン領域ごとにAPIを分ける。JavaScriptエンジンと画像デコーダーを同じ巨大インターフェースで扱わない。

### 4.1 共通メタデータ

概念上、各エンジンは次の情報を提供する。

| 項目 | 型の例 | 説明 |
|---|---|---|
| id | String | 一意のエンジンID |
| version | String | エンジンバージョン |
| domain | EngineDomain | JS、HTML、Network等 |
| capabilities | Set<Capability> | 対応機能 |
| supportedAbis | Set<String> | 対応ABI |
| executionModes | Set<ExecutionMode> | JIT、AOT、Interpreter等 |
| stability | StabilityState | 利用可否・安定性状態 |
| constraints | ConstraintSet | OS、メモリ、GPU等の要件 |

### 4.2 ライフサイクル契約

各Adapterは、領域に応じた型付きAPIと次のライフサイクルを実装する。

1. `describe()`: メタデータ・能力を返す。
2. `initialize(config)`: 必要なネイティブ資源を初期化する。
3. `healthCheck()`: 利用可能状態を返す。
4. `execute(request)`: 領域固有の処理を実行する。
5. `cancel(taskId)`: キャンセル可能な処理を停止する。
6. `shutdown()`: スレッド・ヒープ・ネイティブ資源を解放する。

処理ごとにキャンセル可能性や同期/非同期の性質は異なるため、領域固有APIで明示する。すべてを同期関数に統一しない。

### 4.3 JavaScriptランタイム契約

JavaScript Adapterは少なくとも以下の操作を提供する。

- Runtime / Isolate / Context / Realm の生成と破棄
- スクリプトのコンパイル・実行
- Promise Job / Microtask Queue の処理
- タイマー・イベントループとの連携
- Native binding / Host callback の登録
- Worker等の独立実行環境の生成（段階導入）
- メモリ制限、実行時間制限、終了処理
- 例外・スタック情報の共通形式への変換

**重要:** 各エンジンのRealm、ヒープ、関数、オブジェクトはエンジン固有である。V8のオブジェクトをJavaScriptCoreへ直接渡すなど、ランタイム間の内部オブジェクト共有を設計前提にしない。

## 5. Engine Manager 内部設計

```mermaid
flowchart TD
    Request[Engine Request] --> Manager[EngineManager]
    Manager --> Registry[EngineRegistry]
    Registry --> Candidates[Candidate List]
    Candidates --> Filter[Capability / Platform Filter]
    Filter --> Policy[Selection Policy]
    Policy --> Selector[EngineSelector]
    Selector --> Adapter[Selected Adapter]
    Adapter --> Runtime[Engine Runtime]
    Runtime --> Metrics[Execution Metrics]
    Metrics --> Profile[Device Profile Store]
    Profile --> Policy
    Manager --> Health[Health Monitor]
    Health --> Registry
```

### 5.1 EngineRegistry

- 起動時に利用可能なAdapterを登録する。
- IDの重複を拒否する。
- 登録後のメタデータは不変スナップショットとして参照できるようにする。
- ネイティブライブラリがロードできないエンジンは利用不可状態として記録し、他のエンジンの起動を妨げない。
- エンジンの登録順を選択優先度として暗黙利用しない。

### 5.2 EngineManager

- Adapterの初期化・再利用・終了を管理する。
- 同一エンジンの重複初期化を防ぐ。
- 初期化中・実行中・停止中の状態遷移を管理する。
- ページやRealmなどの所有者とランタイムの寿命を紐づける。
- 破棄済みランタイムへの呼び出しを拒否する。

### 5.3 状態モデル

```mermaid
stateDiagram-v2
    [*] --> Discovered
    Discovered --> Available: capability check passed
    Discovered --> Unavailable: load / ABI / OS failure
    Available --> Initializing: initialize
    Initializing --> Ready: success
    Initializing --> Failed: error / timeout
    Ready --> Running: execute
    Running --> Ready: completed
    Running --> Degraded: repeated timeout / recoverable fault
    Ready --> ShuttingDown: shutdown
    Degraded --> ShuttingDown: isolate / reset
    Failed --> ShuttingDown: cleanup
    ShuttingDown --> Stopped
    Stopped --> [*]
```

状態は単一の真偽値ではなく、診断可能な状態とエラー理由を持つ。クラッシュしたネイティブコードは同じプロセス内で必ず安全に回復できるとは限らないため、回復可能性を過大評価しない。

## 6. エンジン選択設計

### 6.1 選択要求

選択要求には次の情報を含める。

- 対象領域（例: JavaScript）
- 必須Capability
- 任意Capability
- 実行コンテキスト（ページ、Realm、Worker等）
- 端末・OS・ABI情報
- ユーザー設定（Auto / Pinned）
- 性能目標（低遅延、低メモリ、省電力等）

### 6.2 選択手順

1. 対象領域の登録エンジンを列挙する。
2. ABI、OS、ハードウェア、ライセンス・配布条件などの利用条件を確認する。
3. 必須Capabilityを満たさない候補を除外する。
4. 障害状態・クールダウン中の候補を除外または減点する。
5. ユーザーが固定指定している場合はその指定を評価する。
6. Autoの場合は対象用途の測定プロファイルで候補を評価する。
7. 既存の実行コンテキストを移行できない場合は、途中切り替えを禁止する。
8. 選択ID、バージョン、理由、評価値を記録する。

### 6.3 スコアリング

互換性・利用可能性はスコアではなく、まず必須条件として判定する。候補通過後に用途別のスコアを計算する。

概念式:

```text
score(engine, workload) =
    w_latency   * normalized_latency
  + w_throughput* normalized_throughput_cost
  + w_memory    * normalized_memory
  + w_energy    * normalized_energy
  + w_stability * normalized_failure_risk
  + w_startup   * normalized_startup_cost
```

各指標は「小さいほど良い」コスト値へ正規化してから合算する。測定値のない指標をゼロコストとして扱わない。データ不足時は既定ポリシーへ戻す。

### 6.4 手動固定とフォールバック

- Auto: 条件を満たす候補から選択する。
- Pinned: 指定エンジンを優先する。
- 指定エンジンが未導入・非対応・初期化失敗の場合、設定に応じてエラーを表示するか、明示的なフォールバックを行う。
- フォールバックした場合はUIまたは診断ログでユーザーに知らせる。
- 固定指定を黙って別エンジンへ変更しない。

### 6.5 ヒステリシス

- 小さなスコア差では切り替えない。
- 最低使用期間または最低サンプル数を設ける。
- 起動直後のノイズが大きい測定値を選択に使わない。
- 切り替えコストが利益を上回る場合は現状維持する。

## 7. ベンチマーク設計

### 7.1 測定モード

- **起動測定:** ライブラリロード、初期化、Realm生成。
- **合成ベンチマーク:** 同一入力のCPU・ランタイム処理。
- **機能ベンチマーク:** DOM連携、Promise、文字列、正規表現等。
- **実ページ計測:** ナビゲーションから描画完了までの実測。
- **長時間計測:** メモリ増加、GC、発熱、安定性。

### 7.2 測定ルール

- ウォームアップと本測定を分離する。
- 複数回測定し、中央値・分散・外れ値を保存する。
- 冷間起動と温間起動を分ける。
- 同じ端末、OS、電源状態、ネットワーク条件で比較する。
- 温度上昇やサーマルスロットリングを記録する。
- ページの副作用を避けるため、複数エンジンで同一ページを本番同様に同時実行して順位付けしない。
- 実行時間だけでなく、メモリ、失敗率、互換性を記録する。

### 7.3 プロファイル保存

プロファイルは概念上、次のキーで識別する。

```text
deviceFingerprint
+ androidApiLevel
+ abi
+ engineId
+ engineVersion
+ buildVariant
+ benchmarkSuiteVersion
```

個人情報を含む識別子を使用しない。端末情報は性能プロファイルに必要な最小限とする。古い測定値には有効期限を設け、エンジン更新後に再測定する。

## 8. スレッド・タスクモデル

### 8.1 基本スレッド

| 実行領域 | 主な処理 | 原則 |
|---|---|---|
| UI Thread | 入力、画面更新、Android View | 長時間処理を実行しない |
| Browser Control | ナビゲーション、タブ、状態管理 | UIと重い処理を分離 |
| JS Thread | Realmのイベントループ | Realmごとの順序を維持 |
| Network Workers | 接続、転送、キャッシュ | 同時接続数と優先度を制限 |
| Parser Workers | 独立した解析タスク | DOM依存関係を守る |
| Decode Workers | 画像・メディアのデコード | メモリ上限を設ける |
| Render / Compositor | 表示リスト、フレーム合成 | フレーム期限を意識する |

実際のスレッド数は固定値にせず、端末のCPUコア数、メモリ、負荷、Androidのスケジューリングを考慮して制限する。

### 8.2 Task Scheduler

タスクには以下を持たせる。

- taskId、domain、priority
- dependencyIds
- deadline / timeout
- cancellationToken
- estimatedMemoryCost
- foreground / background
- completion callbackまたはfuture

優先度は少なくとも、ユーザー操作、表示クリティカル、通常、バックグラウンドに分類する。飢餓を防ぐため、低優先度タスクにも実行機会を与える。

### 8.3 並列実行の制約

- 同一Realm内のJavaScript実行順序を壊さない。
- DOMの同時更新競合を許可しない。
- CSS計算・レイアウト・描画の依存関係を明示する。
- キャンセル済みナビゲーションの古い結果を画面へ反映しない。
- 同一キャッシュキーやCookieの更新を適切に同期する。
- メモリ上限に達した場合は低優先度タスクを停止・延期する。

## 9. ページ読み込みシーケンス

```mermaid
sequenceDiagram
    participant UI as Android UI
    participant BC as Browser Core
    participant NM as Network Manager
    participant HP as HTML Parser
    participant DOM as DOM
    participant JS as JS Runtime
    participant CSS as Style/Layout
    participant RC as Renderer

    UI->>BC: navigate(url)
    BC->>BC: create NavigationContext
    BC->>NM: request document
    NM-->>BC: response headers/body stream
    BC->>HP: feed HTML chunks
    HP->>DOM: construct DOM
    HP-->>BC: script/style/resource references
    BC->>NM: fetch required resources
    BC->>JS: execute scripts at defined checkpoints
    JS->>DOM: DOM API operations
    DOM->>CSS: invalidate style/layout
    CSS->>RC: produce display data
    RC-->>UI: submit frame
    UI-->>BC: frame presented / progress update
```

これは概念シーケンスであり、実装ではHTMLパーサーの停止・再開、同期スクリプト、defer/async、スタイルシート、イベントループ、ネットワークストリームなどHTML仕様に従う必要がある。

## 10. ナビゲーションとキャンセル

各ナビゲーションに一意のNavigation IDを割り当てる。

- 新しいナビゲーション開始時に旧NavigationContextをキャンセルする。
- 旧リクエスト・解析・デコード・描画タスクの結果を破棄する。
- 同じタブ内でもNavigation IDが異なる結果を誤って反映しない。
- リダイレクト、履歴移動、再読み込みを区別する。
- ページ破棄時にRealm、タイマー、イベントリスナー、ネットワーク処理を解放する。

## 11. ネイティブ境界とJNI設計

### 11.1 JNIの基本方針

- JNI呼び出しをAdapter層に集約する。
- Java/Kotlinオブジェクトを長期間Global Referenceとして保持しない。
- ネイティブからJavaへ戻るコールバックのスレッドを明示する。
- JNI境界で例外を握りつぶさず、共通エラー形式へ変換する。
- 大きなデータは無駄なコピーを避けるが、所有権と寿命を明確にする。
- JNI参照、ネイティブポインター、ランタイムが解放済みでないことを検証する。

### 11.2 V8 Adapterの責務

V8 AdapterはV8固有の初期化・Isolate・Context・Handle管理を隠蔽する。V8の公開APIを使用し、内部実装への不安定な依存を避ける。

- V8 Platformの初期化と終了管理
- IsolateとContextの所有権
- Isolate Locker等、V8が要求するスレッド規則の遵守
- HandleScopeの適切な寿命管理
- Promise / Microtaskのブラウザイベントループ連携
- Host APIとDOM binding
- エラー・スタックトレース変換
- JIT利用可否の検査とフォールバック
- 外部メモリ・ヒープ上限と終了処理

V8のビルド設定、GN引数、NDK/Clangバージョン、依存関係、ソースバージョンはビルド文書で固定する。JITの利用可能性はAndroidのバージョン、アプリの実行環境、セキュリティ制約、配布条件を実機で確認する。

## 12. DOM / CSS / Layout / Rendering 境界

### 12.1 DOM

DOMはページ単位の所有権を持つ。ノード変更はDOMの管理層を通して行い、変更通知をスタイル・レイアウトへ伝える。JavaScriptエンジン固有のラッパーはAdapter側で管理し、DOMノード本体の寿命と同期させる。

### 12.2 CSSとレイアウト

- CSS Parser: CSSテキストを構文構造へ変換する。
- Style Resolver: カスケード、継承、セレクターを評価する。
- Layout: ボックスツリー等からサイズ・位置を計算する。
- Paint: 描画命令・表示リストを生成する。

これらを単一の「CSSエンジン」として混同しない。スタイル無効化範囲を管理し、可能な範囲で部分再計算を行う。

### 12.3 Rendering

描画層はDOMやCSSの内部構造に過度に依存せず、描画命令を受け取る。GPUバックエンドの切り替えはフレーム境界またはサーフェス再生成など安全な境界で行う。GPU利用失敗時のCPU描画フォールバックを用意する。

## 13. 通信・キャッシュ設計

通信層はHTTP実装を差し替えられるようにするが、Cookie、TLS検証、キャッシュ、リダイレクト、認証、CORS等のブラウザポリシーは通信Adapterの外側を含む共通層で一貫して管理する。

- 接続プールと同時接続数を管理する。
- HTTPキャッシュとメモリキャッシュを分離する。
- Cookie・認証情報の保存ポリシーを統一する。
- 証明書検証を無効化する開発用回避策を本番へ持ち込まない。
- リクエスト優先度とキャンセルをサポートする。
- HTTP/2・HTTP/3は実装・OS・サーバー条件を検証して有効化する。

## 14. セキュリティ設計

- 外部コンテンツの解析・実行を信頼しない。
- JavaScript実行時間、メモリ、再帰、Worker数などに上限を設ける。
- Same-Origin Policy、CORS、CSP、Cookie属性、TLS証明書検証を段階的に実装・テストする。
- JavaScriptからAndroidの任意機能へ無制限にアクセスさせない。
- ファイルアクセス、カメラ、マイク、位置情報等はユーザー権限とオリジンポリシーを経由させる。
- ネイティブライブラリの依存・バージョン・ライセンス・脆弱性を台帳化する。
- クラッシュレポートにCookie、URLクエリ、フォーム入力などの機密情報を不用意に含めない。

## 15. エラー処理と診断

共通エラーは少なくとも次の分類を持つ。

| 分類 | 例 | 対応 |
|---|---|---|
| Unsupported | 必須機能がない | 候補から除外、説明を表示 |
| Initialization | ライブラリロード失敗 | AdapterをUnavailableにする |
| Timeout | 初期化・実行が時間超過 | キャンセル、クールダウン |
| ResourceLimit | メモリ・タスク上限 | タスク停止、負荷軽減 |
| EngineFault | 例外・異常終了 | 状態更新、診断ログ |
| NavigationCancelled | ページ遷移で旧処理を中止 | 古い結果を破棄 |
| PlatformUnavailable | GPU/JIT等が利用不能 | 代替経路へフォールバック |

診断ログには時刻、Navigation ID、Engine ID、バージョン、処理時間、エラー分類を含める。ページ内容やユーザー入力は原則記録しない。

## 16. 設定データモデル

ユーザー設定の概念モデル:

```json
{
  "engineSelectionMode": "AUTO",
  "pinnedEngines": {
    "javascript": null,
    "network": null,
    "image": null,
    "graphics": null
  },
  "fallbackPolicy": "ASK_OR_NOTIFY",
  "performanceProfile": "BALANCED",
  "diagnosticsEnabled": true
}
```

これは設計例であり、確定した永続化スキーマではない。設定のバージョンを持たせ、将来の更新時にマイグレーションできるようにする。個別領域ごとにAuto/Pinnedを設定できるようにする。

## 17. テスト設計

### 17.1 テスト階層

| テスト | 対象 | 目的 |
|---|---|---|
| Unit | Selector、Registry、Scheduler | ロジックと状態遷移 |
| Adapter | 各エンジン境界 | API変換、例外、寿命 |
| Integration | JS + DOM、Network + Parser | モジュール間連携 |
| Web compatibility | HTML/CSS/JS機能 | 標準機能と互換性 |
| Stress | 長時間・大量リソース | メモリ・安定性 |
| Performance | 起動、JS、描画、通信 | 速度と回帰 |
| Device | 実Android端末 | ABI、JIT、GPU、熱、電力 |

### 17.2 初期必須テスト

- エンジンID重複登録を拒否する。
- 非対応ABIのエンジンを選択しない。
- 必須Capabilityが不足するエンジンを選択しない。
- 手動固定エンジンが利用不能な場合、設定どおりに通知・フォールバックする。
- 初期化失敗したエンジンを候補から外す。
- タイムアウト後にタスクとリソースを解放する。
- キャンセル済みNavigationの結果を表示しない。
- 同一RealmのJavaScript実行順序を維持する。
- ベンチマークデータがない場合に安全な既定経路を使用する。
- エンジン更新時に古い性能プロファイルを再評価する。

## 18. ビルド・依存関係管理

- Android Gradle Plugin、Gradle、Kotlin、JDK、NDK、CMake、Clangのバージョンを固定する。
- ネイティブエンジンのソースバージョンと取得元を記録する。
- ビルドフラグを再現可能な形で保存する。
- ARM64以外のABIを追加する場合は、個別のビルド・テスト対象として扱う。
- エンジンごとにビルド成果物とキャッシュキーを分離する。
- ライセンス通知と第三者ソフトウェア一覧をAPKへ同梱する。
- CIでは不要なランナー領域を整理するが、SDK/NDKやキャッシュを誤削除しない。
- 失敗時にどのエンジン・タスクで失敗したか分かるログを出す。

## 19. 実装順序と完了条件

| 順序 | 実装項目 | 完了条件 |
|---|---|---|
| 1 | Androidアプリ骨格 | ARM64 APKをビルド・起動できる |
| 2 | engine-api | 型・契約・エラー分類が定義される |
| 3 | EngineRegistry / Manager | Fake Adapterを登録・初期化・停止できる |
| 4 | EngineSelector | Capability・Pinned・Autoをテストできる |
| 5 | V8 Adapter | ARM64でRuntime/Contextを作成しJSを実行できる |
| 6 | Event Loop連携 | Promise/Microtask/Timerの基本テストが通る |
| 7 | Host Binding | 最小DOM APIとの連携が動く |
| 8 | Benchmark | 端末別の測定結果を保存・参照できる |
| 9 | JSC Adapter | 同一テスト群で比較できる |
| 10 | SpiderMonkey Adapter | 同一テスト群で比較できる |
| 11 | HTML/CSS/Render | 段階的にページ表示を実現する |
| 12 | Scheduler | 独立タスクの優先度・キャンセルを制御できる |
| 13 | Auto Selection | 実測データと互換性に基づき選択できる |

## 20. 未確定事項・実装前の検証ゲート

以下は実装前に調査・実機検証が必要であり、本書では確定事項として扱わない。

- V8の対象バージョン、GNビルド設定、Android向けJIT実行条件
- Android NDK / Clang / CMakeの互換バージョン
- JavaScriptCoreおよびSpiderMonkeyのAndroid ARM64ビルド方法とライセンス
- HTML parser、CSS parser/style engine、layout engineの組み合わせ
- DOM bindingの所有権・GC連携設計
- GPU backendの端末別安定性とフォールバック
- Cronet / OkHttp / Android HttpEngineの採用条件
- マルチプロセス化が必要な範囲とAndroid上の実現方法
- APKサイズ、初期起動時間、メモリの許容予算
- 実機ベンチマークの対象端末・比較ブラウザ・代表サイト

検証結果を得た項目から本書を更新し、未検証の技術を「実装済み」「完全対応」と表現しない。

## 21. 設計変更ルール

- モジュール境界や共通APIを変更する場合は、影響範囲と移行方法を記録する。
- エンジンを追加する場合は、ライセンス、ビルド、ABI、能力、テスト、サイズを確認する。
- 自動選択の重みを変更する場合は、ベンチマーク根拠を残す。
- Web標準やセキュリティ動作を変更する場合は、互換性テストを追加する。
- 実装と設計が異なる場合は、実装を無理に設計へ合わせず、根拠とともに設計書を更新する。
