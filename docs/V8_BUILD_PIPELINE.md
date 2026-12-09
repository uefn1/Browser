# V8 Android ARM64 ビルドパイプライン

## 方針

- 上流V8をソースからビルドし、独自実装のJavaScriptエンジンで置き換えない。
- V8のソースはコミットSHAで固定し、DEPS依存関係もそのコミットのものを取得する。
- 初期ターゲットはAndroid `arm64-v8a`。
- V8を単一の静的ライブラリ `v8_monolith` として生成し、JNIブリッジからリンクする。
- V8のビルドは通常のAPKビルドから分離し、専用GitHub Actionsを手動実行する。V8のフルビルドで通常のAPK更新を遅くしないため。

## 固定ソース

- Repository: https://chromium.googlesource.com/v8/v8.git
- Commit: `89da89877128f3f42d4d44cd40779e0973588448`
- 依存取得: `gclient sync --no-history`
- Android SDK/NDK依存: V8のDEPSと `.gclient target_os = ["android"]` により取得

コミットを更新するときは、V8本体とDEPSを同時に更新し、必ずビルドとAPI検証を行う。

## GN設定

```gn
is_debug = false
target_os = "android"
target_cpu = "arm64"
v8_target_cpu = "arm64"
is_component_build = false
v8_monolithic = true
v8_use_external_startup_data = false
symbol_level = 0
```

`v8_monolithic` は component build と併用できず、外部 startup data とも併用できない。ビルド生成時にこの制約を満たす。

## 実行

GitHub Actions の **Build V8 for Android ARM64** を `workflow_dispatch` で実行する。

生成物:
- `lib/arm64-v8a/libv8_monolith.a`
- `include/` 以下の公開ヘッダー
- `args.used.gn` / `args.full.txt`
- `V8_COMMIT` / `TARGET`

## 次の統合作業

1. 生成Artifactをアプリのネイティブビルドへ取り込む。
2. CMakeで `libv8_monolith.a` とAndroidシステムライブラリをリンクする。
3. JNI層でPlatform / Isolate / Contextの生成・破棄を実装する。
4. 文字列入力・文字列出力による最小評価テストを作成する。
5. APKにARM64の共有ライブラリを格納し、実機で起動・実行を検証する。
6. イベントループ、Promise microtask、DOM/Web APIブリッジを段階的に追加する。

## 完了判定

V8のソースビルドArtifactを作れただけでは「V8統合済み」としない。APKにJNIブリッジとV8共有ライブラリが入り、Android端末上でJavaScript評価テストが成功して初めてV8統合の第一段階を完了とする。

## 参考

- [V8 Android cross-compilation](https://v8.dev/docs/cross-compile-arm)
- [V8 GN build](https://v8.dev/docs/build-gn)
