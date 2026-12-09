# V8 Android 統合詳細仕様書

> Project: uefn1/Browser  
> Branch: main  
> Status: 統合設計・検証計画（実装完了を意味しない）  
> Related: [PROJECT_PLAN.md](PROJECT_PLAN.md) / [TECHNICAL_DESIGN.md](TECHNICAL_DESIGN.md) / [ENGINE_API_SPEC.md](ENGINE_API_SPEC.md)

## 1. 目的

V8をAndroid ARM64向けJavaScriptエンジンとしてBrowserへ統合し、ページ単位のJavaScript Realm、ブラウザイベントループ、DOM Host API、メモリ管理、診断、ベンチマークを接続する。

V8ライブラリをAPKへ含めるだけでは統合完了ではない。HTMLからのscript実行、DOM API、Promise/Microtask、タイマー、例外、ナビゲーション破棄、セキュリティ制限まで一貫して動作することを完了条件とする。

## 2. スコープと非目標

### 2.1 初期スコープ
- Android ARM64（arm64-v8a）
- V8公開APIを利用するネイティブAdapter
- JNI境界とRuntime/Isolate/Contextの所有権
- JavaScript評価と例外変換
- Promise/Microtaskとブラウザタスクキューの接続
- Host bindingの基礎
- JIT / 非JIT実行経路の検出・検証
- メモリ制限、終了、診断、テスト

### 2.2 初期段階で保証しないもの
- Chrome/Blinkと同等のWeb互換性
- V8単体導入だけで完成するDOM・CSS・HTML実装
- 既存IsolateやRealmを他エンジンへ移送する機能
- 全Android端末でのJIT利用
- すべてのV8ビルド構成での同一性能
- 実機測定前の「最速」性能保証

## 3. V8の位置づけ

V8はJavaScript/WebAssemblyランタイムであり、HTMLパーサー、DOM、CSS、レイアウト、ネットワーク、描画を提供するブラウザ全体ではない。Browser Coreがこれらの機能を提供し、V8 AdapterはJavaScript実行とHost API連携を担当する。

## 4. ソース・バージョン管理方針

- V8の正式な上流リリースまたは固定コミットを採用する。
- ビルド時に動くブランチ先端を取得しない。
- 採用版、コミットSHA、取得元、取得日時、パッチ一覧を記録する。
- V8と同梱依存（例: GN/Ninja/Clang等）のバージョンを固定する。
- 上流更新は独立した変更として行い、API・ビルド・性能・互換性テストを再実行する。
- ローカルパッチは最小限にし、理由と上流追跡先を記録する。
- V8のライセンス・第三者通知をAPK配布物へ含める。

特定バージョン番号は、実際のAndroid NDK、ビルド環境、上流サポート状況を確認してから決定する。未確認のバージョンを固定値として推奨しない。

## 5. ビルド構成

### 5.1 ターゲット
- Android ABI: arm64-v8a
- CPU: Android NDKがサポートするARM64ターゲット
- 出力: V8本体と必要な補助ライブラリを含むネイティブ成果物
- Browser連携: JNI Adapterを介する

### 5.2 ビルド入力の固定
ビルド再現性のため、次を記録する:
- V8 commit / release
- depot_tools revision
- GN / Ninja / Clang toolchain
- Android NDK / SDK
- target OS / API level
- target CPU / ABI
- GN args
- ビルドモード（debug / release）
- 有効化したV8機能（JIT等）
- パッチと依存リビジョン

### 5.3 GN引数の扱い
GN引数はV8の採用リビジョンと公式ビルド設定に合わせて定義する。過去のブログや別バージョンの設定を無検証でコピーしない。生成されたargs.gnをCI artifactまたはログとして保存する。

ビルド検証では:
1. クリーン環境で依存取得
2. ARM64 Android向けGN生成
3. Ninjaビルド
4. ELF ABI・依存ライブラリ確認
5. JNI Adapterとのリンク
6. APKへの格納とロード確認
7. 端末上でIsolate生成・簡単なJS実行

### 5.4 ビルド時間・キャッシュ
- V8ソース、depot_tools、ビルド出力のキャッシュキーにコミット・ツールチェーン・GN argsを含める。
- キャッシュ不一致時に古いオブジェクトを流用しない。
- 変更のないV8を毎回フルビルドしない。
- CIランナーの不要ファイル整理は、必要なSDK/NDK/ツールを削除しない安全なallowlist/容量確認方式で行う。
- 生成物とログを保存し、失敗箇所を分離する。
- 並列ビルド数はメモリ上限に合わせる。過剰並列でOOMを起こさない。

## 6. ネイティブAdapter構成

概念構成:

```text
engine-js-v8/
  src/main/
    kotlin-or-java/
      V8EngineAdapter
      V8RuntimeHandle
      V8RealmHandle
    cpp/
      v8_platform_manager
      v8_runtime
      v8_realm
      v8_jni_bridge
      v8_host_bindings
      v8_exception_mapper
  CMakeLists.txt
  build/
    v8-build-config
```

ファイル名・言語は既存リポジトリを確認して決定する。上記は責務分割案である。

Adapter責務:
- V8初期化とPlatform寿命管理
- Isolate / Contextの生成と破棄
- V8 API呼び出しを単一境界に集約
- HandleScope等のスコープ管理
- スクリプトコンパイル・実行
- 例外とスタック情報の変換
- Microtask checkpoint
- Host binding
- メモリ・時間制限
- JIT機能状態と診断情報の公開

## 7. V8オブジェクト所有権

### 7.1 所有階層

```text
V8PlatformManager (process scope)
  └── V8Runtime (owned by Browser runtime manager)
       └── Isolate (single owner / thread policy)
            └── Context / Realm (page or worker scope)
                 └── persistent handles / host wrappers
```

- V8 Platformの初期化はプロセス内で重複させない。
- Isolateの所有者と実行スレッドを明確にする。
- Contextはページ/Realm単位で管理する。
- HandleScopeはV8 API呼び出しの適切な範囲で作成する。
- Persistent handleは必要最小限にし、所有者の破棄時に必ず解放する。
- Java/Kotlin側のハンドルはネイティブポインターの寿命を越えて使用しない。
- 解放済みハンドルへのアクセスを拒否する。

### 7.2 スレッド規則
V8 APIのスレッド規則に従う。単一Isolateへの同時アクセスを無制限に許可しない。必要な場合のみV8が提供する同期機構を正しく利用する。Realmのイベントループ順序をスレッド並列化で壊さない。

## 8. JavaScript評価パイプライン

```text
HTML script scheduling
  -> Browser JS task queue
  -> V8 Adapter
  -> Isolate / Context scope
  -> Compile / Run
  -> Exception mapping
  -> Microtask checkpoint at defined event-loop point
  -> Browser task queue continues
```

評価要求は少なくとも次を持つ:
- script sourceまたはsource handle
- URL / source name（診断用。機密情報の扱いに注意）
- line/column offset
- script type（classic / module等、段階導入）
- Navigation ID / Realm ID
- execution deadline
- cancellation state

同期評価APIで長時間処理をUIスレッド上に実行しない。スクリプト実行中のナビゲーション破棄・タイムアウトを検知できるようにする。

## 9. Promise・Microtask・イベントループ

V8のMicrotask QueueとBrowserのタスクスケジューラーを接続する。

- Promise reaction等のMicrotaskを、ブラウザのイベントループで定義したチェックポイントに処理する。
- Microtask checkpointを任意のタイミングで重複実行しない。
- 一つのタスク完了後のチェックポイント、イベント配送、タイマー、描画更新の順序を仕様に沿って設計する。
- Microtaskが無限に増える場合にUIが永久停止しないよう、ブラウザ全体のスケジューリング・安全策を検討する。ただし標準の実行意味論を壊す独自打ち切りを安易に導入しない。
- setTimeout / setIntervalはV8内部タイマーに任せず、Browser Timer Serviceが管理し、期限到来時に適切なJSタスクを投入する。
- requestAnimationFrameは描画フレームスケジューラーと接続する。

## 10. DOM・Web API Host Binding

V8はDOMを内蔵しない。Browser CoreがDOM実装を所有し、V8 AdapterはJavaScriptから呼び出せるラッパーを提供する。

初期段階:
1. console（診断用途）
2. globalThis / 基本グローバル
3. documentの限定的な読み取り・操作API
4. Element / Nodeの基本操作
5. addEventListener / removeEventListener
6. Promiseとタイマー連携
7. fetch等の非同期API（Network/Security層完成後）

Host binding要件:
- オリジン・権限・セキュリティポリシーをBrowser Coreで判定する。
- JavaScriptへAndroid Contextや任意のJavaオブジェクトを直接公開しない。
- DOM wrapperとDOM nodeの寿命を同期する。
- Detached node、ページ破棄、Navigation ID変更時の参照を安全に扱う。
- ネイティブコールバックから例外を適切に伝播する。
- 重い処理や同期I/OをHost callback内で行わない。
- クロスオリジン制約をbinding層だけでなく共通セキュリティ層でも強制する。

DOM APIは段階的に増やし、未対応APIは明示的な未対応状態にする。存在するように見せて何も起きないスタブを作らない。

## 11. JIT・実行モード

V8の実行モードはビルド設定・ランタイム設定・OS制約の組み合わせで決まる。Android ARM64で常にJITが使用できると仮定しない。

検証項目:
- 採用V8版がAndroid ARM64で提供する実行パイプライン
- JIT関連ビルド設定と実行時機能状態
- Androidバージョン・端末・アプリ配布条件
- 実行可能メモリの確保・書き込み・実行に関する制約
- セキュリティ機構・ポリシーによる失敗
- JIT無効時のインタープリター等へのフォールバック
- 起動時間、初回実行、長時間実行の性能差

JITが利用不能の場合でもJavaScript実行自体を失敗させない。JITの有効・無効は推測で判定せず、ビルド情報とランタイム診断、実機テストで確認する。JIT有効を示すだけの設定値を「JIT動作確認済み」と扱わない。

## 12. メモリ・GC・リソース制限

- Isolateごとにメモリ予算を管理する。
- ページ破棄時にContext、Persistent handle、Host wrapperを解放する。
- 外部メモリをV8へ関連付ける場合、外部メモリ増減を正しく通知する。
- GC実行時間と停止時間を計測する。
- メモリ上限到達時の動作を定義し、OOMによるプロセス全体のクラッシュを避ける。
- ArrayBuffer等の大容量データのコピーを抑える場合も、所有権と寿命を明示する。
- GCやメモリ回収をUIスレッドで不用意に強制しない。

## 13. セキュリティ

- 任意のネイティブ関数をJSへ公開しない。
- Host bindingは明示的なallowlistにする。
- ページごとのRealm分離とオリジン境界を維持する。
- JavaScript実行時間、メモリ、Worker、外部リソースに制限を設ける。
- V8のセキュリティ更新を追跡し、採用版の更新計画を持つ。
- クラッシュ・例外ログからCookie、認証情報、フォーム値を除外する。
- ネイティブライブラリのシンボル・バージョン・ライセンスを記録する。

## 14. エラー処理

| エラー | 期待動作 |
|---|---|
| V8 library load failure | V8をUnavailableにし、選択ポリシーへ通知 |
| Platform initialization failure | Runtime生成を停止し、原因を記録 |
| Isolate creation failure | メモリ・状態を確認し、再試行可否を判断 |
| Compile error | JS例外としてページへ通知 |
| Runtime exception | 例外・スタックを共通形式へ変換 |
| Execution timeout | 実行停止可否を確認し、Realm状態を隔離 |
| Out of memory | Realmを破棄またはページをエラー状態にする |
| JNI exception | 境界で捕捉・変換し、未処理例外を残さない |
| JIT unavailable | 対応する非JIT経路へフォールバック |
| Navigation cancelled | 古い結果とコールバックを破棄 |

ネイティブクラッシュ後に同一プロセス内のV8状態が必ず回復できるとは限らない。復旧可能性を誇張せず、必要ならプロセス再起動やページ再読み込みを選択する。

## 15. テスト計画

### 15.1 ビルド・ロード
- arm64-v8a ELF確認
- APK内ライブラリ配置確認
- 実機でのdlopen / JNIロード
- 依存ライブラリ不足・ABI不一致テスト

### 15.2 JavaScript基礎
- 数値、文字列、配列、オブジェクト
- 関数、クロージャ、例外、正規表現
- Promise、async/await、Microtask順序
- BigInt、Map、Set、Symbol等の対応確認
- ES Modules（対応段階を明記）
- WebAssembly（別フェーズ）

### 15.3 Browser統合
- script要素からの実行
- inline / external script
- defer / asyncの順序
- DOM読み書き
- イベントリスナー
- タイマー
- Promiseとfetchの連携
- ページ遷移・キャンセル時の破棄
- 同一オリジン・クロスオリジン境界

### 15.4 安定性・性能
- 繰り返しRealm生成・破棄
- メモリ増加とGC
- 長時間実行
- CPU負荷・発熱
- JIT有効/無効の実測比較
- cold/warm起動
- 代表的なWebページの互換性

## 16. 受け入れ基準

V8統合を「基礎統合完了」と判定するには、以下すべてを満たす:
1. 対象Android ARM64端末でV8ネイティブライブラリをロードできる。
2. IsolateとContextを生成し、基本JavaScriptを実行できる。
3. 例外をブラウザ側へ安全に返せる。
4. Promise/Microtaskの順序テストを通過する。
5. ページ単位のRealm破棄でネイティブ資源が解放される。
6. UIスレッドを長時間ブロックしない。
7. JIT利用状態を実測・診断でき、利用不能時も動作する。
8. JNI・メモリ・ナビゲーションキャンセルのテストを通過する。

「ブラウザJavaScript統合完了」と判定するには、上記に加え、DOM binding、script loading、タイマー、イベント、fetch、セキュリティポリシーの統合テストが必要。

## 17. CI / Release要件

- V8コミットとツールチェーンを固定する。
- V8ビルドキャッシュを入力ハッシュで分離する。
- Adapter単体テストとJNIリンク検証を実行する。
- APKのABI・ネイティブライブラリ・サイズを検証する。
- 失敗時はGN生成、Ninja、リンク、APKパッケージ、実機ロードのどこで失敗したか分類する。
- ReleaseにはAPK、ビルド情報、V8バージョン、ライセンス通知を含める。
- 実機テスト未実施のCI成功を、端末上でのJIT動作保証と混同しない。

## 18. 未確定・実装前検証事項

- 現行リポジトリの言語・Gradle・CMake構成との整合
- V8の採用コミットとAndroidビルド手順
- NDK / Clang / GN引数の互換性
- APK配布時のJIT利用条件
- Android API Levelの最小値
- Isolate数とページ/Workerの対応
- Host binding実装方式
- V8更新時のABI・API互換性とAPKサイズ

各項目は公式上流資料と実際のCI・端末検証で確定する。検証結果を本書へ追記し、設計上の仮定と事実を分けて管理する。
