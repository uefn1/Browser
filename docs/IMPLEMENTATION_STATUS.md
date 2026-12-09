# 実装状況

最終更新: 2026-12-09

設計書・仕様書に対し、実装済み、初期実装、未接続を区別する。

## 共通管理・接続基盤

- Androidアプリ起動時に EngineRegistry / EngineManager を生成
- V8 / JavaScriptCore / SpiderMonkeyを登録
- ドメイン別EngineAdapterを登録し、独立して初期化
- EngineManager.getReadyEngine() で型付きドメインAdapterを取得
- BrowserEnginePipeline が Network → HTML Parser、CSS Parser → Style Resolver → Layout を接続
- Engine初期化失敗を個別に収集し、アプリ起動全体を停止させない

## 実装済みの初期ドメインエンジン

| 領域 | 実装 | 制約 |
|---|---|---|
| HTML Parser | jsoupベースのストリーミング入力・DOM JSON snapshot | ブラウザ完全準拠のスクリプト実行・DOM mutation連携は未実装 |
| CSS Parser | ルール・宣言の解析 | 初期セレクターと宣言の限定サブセット。@rule等は未対応 |
| Style Resolver | タグ/class/id/inline styleの基本カスケード | 完全なCSS cascade、inheritance、pseudo、custom properties等は未対応 |
| Layout | Block flowの基本レイアウト | Flexbox、Grid、inline formatting、fragmentation等は未対応 |
| Graphics | Android Canvas display-list renderer | CPU Canvas初期版。GPU compositor / Vulkan未実装 |
| Network | HTTP(S)取得、応答上限、タイムアウト | ブラウザCookie/cache/HTTP3/streaming/cancellationポリシー未統合 |
| Image | BitmapFactoryの縮小・メモリ上限付きdecode | 全画像形式・色管理の適合性検証は未完了 |
| Media | MediaMetadataRetrieverによるメタデータ取得 | 再生・デコード制御は未接続 |
| Font | Android Paintによる文字計測 | 完全なOpenType shaping / fallback / bidiは未完了 |

## JavaScriptランタイムの状態

- V8: Java Adapter、JNI C++ソース、CMakeの任意リンク経路を追加。Android ARM64 SDKビルドworkflowは別管理。V8 SDK artifactと libbrowser_v8.so のAPK同梱・実行試験は未確認。
- JavaScriptCore: jsc-android AAR依存、JNI C API bridgeソース、CMake targetを追加。APKビルドには成功したが、実機でのロード・評価試験は未確認。
- SpiderMonkey: Java Adapterのみ。Android ARM64 SDK build workflowは実行中（Mozillaソース取得段階）。SDK artifact・JNI接続は未完了。
- JavaScriptのブラウザイベントループ、Promise microtask checkpoint、Web API、DOM binding、Workerは未実装。
- AUTO選択は現時点で実測速度ではなく、互換性確認後の固定優先順位。AUTO / V8 / JSC / SpiderMonkeyの選択UIとSharedPreferences永続化を追加。設定はBrowserEnginePipelineの実行に適用され、WebView内部のJSには適用されない。

## WebViewとの境界

MainActivity の画面表示は現在もAndroid WebView。BrowserEnginePipeline は独立した取得・解析・スタイル・レイアウトAPIを接続するが、画面描画をWebViewから置き換えてはいない。WebView内部のJavaScript実行はV8/JSC/SpiderMonkey Adapterを経由しない。

## 未実装

- WebAssemblyの実行ランタイム
- ブラウザDOMの完全実装、イベント伝播、MutationObserver、script scheduling
- GPU compositor、Flexbox/Grid等の完全なCSS/Layout
- Network cache、Cookie jar、TLS policy、HTTP/2・HTTP/3、ストリーミングキャンセル
- 実測ベンチマーク、端末別プロファイル、スコアによるAUTO選択
- 各ネイティブエンジンのAPK実行・適合性テスト
- Engine lifecycle / registry / selectorのJUnitテストコードは追加済み。Maven CentralのHTTP 429で依存取得に失敗したため、APK公開workflowからテスト実行を分離。テストは未実行。

## 次のゲート

1. Android APKのビルドを通し、各platform adapterのコンパイルを確定する（現行mainで成功）。
2. JSCのAPK内ロード・1+1評価・timeout試験を行う。
3. V8 SDKを生成し、V8 JNI shared libraryをリンクして同じ試験を行う。
4. SpiderMonkeyのAndroid ARM64 build workflowを修正し、JSAPI bridgeを実装する。
5. Browser CoreをWebViewから段階的に独立させ、DOM/event loop/Web APIsを接続する。
6. WebAssembly runtimeと本格的なCSS/Layout/GPU backendを追加する。
7. 適合性ゲート後にベンチマークを収集し、AUTO選択を実測ベースに変更する。

「導入済み」と判定するのは、該当ABIのネイティブライブラリがAPKに含まれ、Androidで実行試験が通った後とする。
