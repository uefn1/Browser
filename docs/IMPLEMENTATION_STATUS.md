# 実装状況

最終更新: 2026-12-09

設計書・仕様書に対し、実装済み、初期実装、未接続、未検証を区別する。

## 共通管理・接続基盤

- Android起動時に EngineRegistry / EngineManager を生成し、各Adapterを独立して初期化。
- V8 / JavaScriptCore / SpiderMonkeyをJAVASCRIPTドメインへ登録。
- EngineManager.getReadyEngine() による型付きAdapter取得。
- BrowserEnginePipelineで Network → HTML Parser → 外部/inline CSS取得・CSS Parser → Style Resolver → Layout → Android Canvas描画を接続。
- Network要求をNavigation ID単位で追跡し、進行中のHTTP要求をキャンセル可能にした。
- Image Decoder / Font / Mediaの型付き呼び出し口をPipelineに追加。
- Engine初期化失敗は個別に収集し、1つのエンジンの失敗で他のAdapterを停止しない。

## ドメインエンジンの実装段階

| 領域 | 実装 | 制約・未完了 |
|---|---|---|
| HTML Parser | jsoupによるストリーミング入力、サイズ/ノード上限付きDOM JSON snapshot | 完全なHTML標準適合、DOM mutation、script scheduling未実装 |
| CSS Parser | ルール/宣言解析。HTML内styleとlink stylesheetを取得 | セレクターと構文の限定サブセット。@rule、CSSOM、全標準未対応 |
| Style Resolver | tag/class/id/inlineの基本カスケード | 完全な詳細度、継承、pseudo、custom properties、invalidations未対応 |
| Layout | 初期Block Flow、テキスト量の概算 | Flexbox、Grid、inline formatting、fragmentation未対応 |
| Graphics | Android Canvas display-list描画。Layout snapshotから初期display listを生成 | CPU描画のみ。GPU/Vulkan compositor未実装 |
| Network | HTTP(S)、応答上限、timeout、Navigation ID別の中断 | Cookie jar/cache/HTTP2/3、TLSポリシー統合、真のstreaming未完了 |
| Image | BitmapFactoryによる縮小・メモリ上限付きdecode | 全形式・色管理の適合性未検証。Pipelineから利用可能 |
| Media | Android MediaMetadataRetrieverによる情報取得 | 再生・デコード制御未接続。Pipelineから利用可能 |
| Font | Android Paintによる文字計測/GlyphRun | 完全なOpenType shaping、bidi、font fallback未対応。Pipelineから利用可能 |
| WebAssembly | 型付きAPIの枠組み | 実ランタイム未導入 |

## JavaScriptランタイム

- **JavaScriptCore**: jsc-android AAR、JNI C API bridge、CMake targetを実装。APKビルドでJSCライブラリ同梱を確認済み。実機ロード・評価・timeout試験は未実施。
- **SpiderMonkey**: Android ARM64 SDK build workflow成功、SDK artifact生成済み。JSAPI JNI bridgeとCMake targetを追加。C++20標準への修正後、JNIコンパイルは進み、生成ヘッダー js-config.h のSDK梱包漏れで失敗。Mozilla object directoryから生成ヘッダーをSDKへ含める修正を追加。APK同梱・実機実行は未確認。
- **V8**: Isolate/Context JNI bridgeとCMake targetを追加。ピン留めしたAndroid ARM64 SDK build workflowを開始。SDK artifact、APK同梱、実機実行は未確認。
- Native JS Runtimeは作成・実行・破棄を同一の専用スレッドで直列化。JSC/SpiderMonkeyのスレッド所有権を維持する。
- AUTO選択: 副作用のない算術ベンチマークを2回warmup + 5 samplesで計測し、中央値をABI/API別に保存。対応可能な全候補に有効な測定値が揃った場合のみ中央値で比較し、それ以外はV8→JSC→SpiderMonkeyの固定優先順位を使用。実機での性能妥当性は未検証。
- UIからAUTO/V8/JSC/SpiderMonkeyを選択できる。設定はBrowserEnginePipeline経由のJS評価に適用し、WebView内部のJavaScriptには適用されない。

## WebViewとの境界

MainActivityの画面表示はAndroid WebViewのまま。独立Pipelineは取得・解析・初期スタイル・レイアウト・Canvas表示APIを提供するが、MainActivityのWebView表示を置き換えてはいない。DOM、window/document、Web API、script要素実行、Promise microtask、Workerも未接続。

## 残作業・受け入れゲート

1. SpiderMonkey JNIのC++20ビルドを通し、APK内にlibbrowser_spidermonkey.soとlibmozjs*.soが入ることを確認。
2. V8 ARM64 SDK生成後、libbrowser_v8.soをビルド・APKへ同梱。
3. JSC/V8/SpiderMonkeyそれぞれでAndroid実行、1+1、Unicode、例外、timeout、close後呼び出しを検証。
4. DOM、イベント伝播、MutationObserver、Web API、script scheduler、microtask、Workerを実装。
5. WebAssembly実ランタイム、GPU compositor、Flexbox/Grid、完全なCSS/Layoutを導入。
6. Cookie/cache/TLS/HTTP2/3、ストリーミングとNavigation cancellationをブラウザ共通ポリシーへ統合。
7. ライフサイクル、Registry、Selector、Cancellation、Timeout、Fallback、Domain adapterのテストを実行。既存JUnit依存取得はMaven Central HTTP 429で失敗したため未実行。
8. 適合性試験を通過したエンジンだけを本番候補とし、端末別実測でAUTOを評価。

**「完全導入」と判定する条件は、該当ABIのネイティブライブラリがAPKに含まれ、Android実行試験と必要な適合性試験が通ること。**
