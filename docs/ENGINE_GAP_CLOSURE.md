# 不足要素の追加計画・SDK台帳

更新日: 2026-12-12  
対象ABI: Android `arm64-v8a`  
最低API: 26（現行アプリ設定に合わせる）

## 1. 今回追加したSDKビルド対象

新規Workflow `.github/workflows/supplemental-engines-android.yml` は、Linuxホスト上でAndroid NDKを使用し、上流ソースを固定バージョンで取得してARM64 Android向け静的ライブラリを生成する。

| 要素 | 固定版 | 役割 | 生成物 |
|---|---:|---|---|
| zlib | 1.3.1 | DEFLATE圧縮、PNG等の基盤 | libz.a |
| libjpeg-turbo | 3.1.1 | JPEGデコード/エンコード | libjpeg.a |
| libpng | 1.6.50 | PNGデコード/エンコード | libpng.a |
| giflib | 5.2.2 | GIFデコード | libgif.a |
| Lexbor | v2.5.0 | HTML5解析、DOM/CSS関連モジュール | Lexbor static libraries |

各SDKは個別GitHub Releaseに分けて公開し、共有Releaseにも統合アーカイブを配置する。Workflowが成功するまでは「ビルド済み」「公開済み」とみなさない。生成物の存在はブラウザへの接続・実行を意味しない。

## 2. 既存SDKと追加SDKの全体像

### JavaScript
- V8
- SpiderMonkey
- JavaScriptCore

### HTML / CSS / Layout
- Servo / Stylo: 統合HTML・CSS・スタイルエンジン候補
- Lexbor: 独立HTML/CSS解析候補
- Lightning CSS: Node-APIパッケージ。Node-APIホストを用意するまではJNIから直接利用不可
- Yoga: Flexbox専用。CSS全体やGridの代替ではない

### Graphics / GPU
- Skia: 2D描画
- Vulkan / OpenGL ES: Android GPU API
- ANGLE: OpenGL ESを別GPUバックエンドへ変換する候補。独立したAndroid ARM64成果物とライセンス・更新追跡を確定してから追加する

### Network / Security
- Cronet: HTTP通信候補
- TLS検証、証明書ピンニングポリシー、Cookie、CORS、CSP、Same-Origin Policyはブラウザ共通層の責務
- BoringSSLはCronet/Chromium依存と重複しやすいため、独立導入せずCronetが提供する暗号・TLS境界を優先する。独自TLS実装を二重に持たない

### Image / Media
- libjpeg-turbo、libpng、giflib、zlib（今回追加）
- libwebp / WebpPlayer（WebP）
- FFmpegKit（メディア候補）
- AVIFはlibavifだけではAV1デコードが完結しない。dav1d等のデコーダーと組み合わせたARM64ビルド・ライセンス確認が必要なため、現時点でAVIF対応済みとは扱わない
- Android MediaCodecを優先し、FFmpegは不足コーデックの補完用途に限定する

### Font / Text
- FreeType
- HarfBuzz
- ICU4C（Unicode、ロケール、双方向テキスト、正規化、セグメンテーション）は追加候補。Android標準ICUとの二重搭載はAPKサイズ・バージョン整合性を評価してから導入する
- FontconfigはAndroidのフォント管理モデルと異なるため、Android標準フォント解決との役割重複を確認してから採否を決める

### WebAssembly
- wasm3
- Wasmtimeは追加候補だが、ブラウザWASM統合では検証・メモリ・ホスト関数・JIT/AOT制約が必要。単純なSDK同梱だけではブラウザのWebAssembly実装にならない

## 3. SDK以外に必須のブラウザ本体

これらは外部エンジンをダウンロードしても得られず、Browserリポジトリ内で実装する必要がある。

| 必須コンポーネント | 必要な責務 | 依存 |
|---|---|---|
| DOM / Node / Document | ノードツリー、属性、Mutation、イベント | HTML Parser |
| HTML Tree Builder | HTML5挿入モード、エラー回復、script pause/resume | LexborまたはServo |
| CSSOM | CSSStyleSheet、CSSRule、CSSStyleDeclaration | CSS Parser |
| Selector / Cascade | セレクター照合、継承、カスケード、疑似要素 | DOM + CSS |
| Style Invalidation | 変更範囲の無効化と再計算 | DOM + Style |
| Layout / Fragment Tree | Block、Inline、Flex、Grid、Position、Overflow | Style |
| Paint / Display List | 描画命令、クリッピング、レイヤー | Layout |
| Compositor | レイヤー合成、Surface、フレーム同期 | Skia + Vulkan/GLES |
| Browser Event Loop | Task、Microtask、Timer、Rendering opportunity | JS Adapter |
| DOM Bindings | JSエンジンとDOMのラッパー、GC連携 | JS + DOM |
| Resource Loader | 画像、CSS、JS、フォント、動画の取得 | Network |
| Navigation / Page Lifecycle | リダイレクト、履歴、キャンセル、破棄 | Browser Core |
| Cache / Cookie / Storage | HTTP Cache、Cookie、LocalStorage、IndexedDB | Security + Network |
| Security Origin Model | Origin、SOP、CORS、CSP、Permissions | Browser Core |
| Media Pipeline | Demux、Codec選択、MediaCodec、AudioTrack | Media |
| Font Resolver | Androidフォント、fallback、emoji、glyph cache | FreeType + HarfBuzz |
| WebAssembly Host | Module、Instance、Memory、Table、Import/Export | WASM runtime |
| Accessibility Tree | セマンティックツリー、TalkBack連携 | DOM |
| DevTools / Diagnostics | Console、Network log、trace、crash diagnostics | 全層 |

## 4. 実装・導入の順序

1. ARM64 SDKの取得・ハッシュ・ライセンス・APIレベルを検証
2. LexborまたはServoのどちらをHTML/CSSの主経路にするか決定（両者のDOMを無条件に混在させない）
3. DOM、イベントループ、Navigation、Resource Loaderを完成
4. CSSOM、Style Resolver、Layout、Paint、Compositorを接続
5. V8を主JSランタイムとしてDOM binding・Microtask・Timerを接続
6. Cronet、TLS/Cookie/SOP/CORSを接続
7. 画像・フォント・メディア・WASMを個別Adapter経由で接続
8. Web Platform Tests、画像形式テスト、クラッシュ・メモリ試験
9. 実機なしのCI統合試験後、実機でGPU/JIT/熱/電力を評価
10. 実測結果に基づきEngineSelectorを有効化

## 5. 受け入れ基準

- ARM64 ELF/静的アーカイブであることを検証する
- NDK/APIレベルと16 KB page alignmentを検査する
- すべてのSDKに上流URL、固定版、SHA256、ライセンスを記録する
- CMake/JNIでリンクできることを確認する
- Adapter契約テストを通す
- ブラウザの実処理経路から実際に呼び出されることを確認する
- 失敗時に安全なフォールバックが機能することを確認する

この表の「SDK取得」「APK同梱」「JNIリンク」「ランタイム統合」「Web標準適合」は別々の完了状態として管理する。
