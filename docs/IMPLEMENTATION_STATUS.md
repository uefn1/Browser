# 実装状況

最終更新: 2026-12-09

この文書は、設計上の予定と実際にコードへ入った機能を区別する。

## 実装済み

- Androidアプリの最小起動構成とURL入力UI
- GitHub ActionsによるDebug/Release APKビルド
- main更新時に `latest` GitHub ReleaseへAPKを自動公開
- Engine API基盤:
  - 処理領域・実行モード・Capabilityの型
  - 不変EngineDescriptor
  - EngineAdapter契約
  - EngineRequest / EngineResult
  - スレッドセーフなEngineRegistry
  - 互換性を先に確認するEngineSelector
  - 独立Adapterの並列初期化と終了を管理するEngineManager

## 未実装・未検証

- V8本体、JNIバインディング、V8 JITの統合
- JavaScriptイベントループ、Promise microtask、Web API、DOMバインディング
- JavaScriptCore / SpiderMonkey Adapter
- 独自HTML/DOM/CSS/Layout/Graphics/Networkエンジン
- 実機でのJIT可否・性能・メモリ測定
- APKへのV8等のネイティブライブラリ同梱

## 次の実装順

1. Engine APIの単体テストとライフサイクル検証
2. Android ARM64向けV8ソース/ビルド構成の固定
3. JNI V8 AdapterとIsolate/Context管理
4. JavaScript実行・例外・タイムアウト・終了処理
5. イベントループとmicrotask checkpoint
6. Web API / DOMブリッジ接続

V8を統合したと判定するのは、実際のV8ネイティブライブラリをAPKへ組み込み、JNI経由の実行テストが通った後とする。
