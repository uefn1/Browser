# APKビルドエラー修正と再設計
# APK Build Failure Repair and Pipeline Redesign

最終更新 / Last updated: 2026-12-10

## 1. 目的 / Purpose

この文書は、Android ARM64向けBrowser APKのビルド失敗、SDKの取り違え、ネイティブリンク不整合、成果物の検証不足を記録する。
This document records Android ARM64 Browser APK build failures, SDK selection races, native-link compatibility risks, and artifact verification gaps.

必須条件 / Requirements:

- Androidアプリは1つだけとする。V8、JavaScriptCore、SpiderMonkeyは同じアプリAPKに含める。
- ABIは `arm64-v8a` とする。
- APKのNDKは `27.2.12479018` に固定し、V8 SDKのNDK metadataと照合する。
- SDKのrevision、workflow run ID、ファイルSHA-256を記録する。
- SDK検証、APKビルド、APK検証を別々の状態として管理する。
- 一部のエンジンが欠けたAPKを成功扱いにしない。
- エミュレーターによるテストは行わない。APKパッケージ検査と実機動作検査を区別する。
- ビルド成功を確認するまでは、修正完了や完全統合済みと表現しない。

- There must be exactly one Android application. V8, JavaScriptCore, and SpiderMonkey are packaged in the same APK.
- The target ABI is `arm64-v8a`.
- The APK uses Android NDK `27.2.12479018`; the V8 SDK metadata must match it.
- Record SDK revisions, workflow run IDs, and SHA-256 hashes.
- Manage SDK validation, APK compilation, and APK verification as separate states.
- An APK missing any required engine library must never be treated as successful.
- Do not run emulator tests. Distinguish APK package inspection from device runtime testing.
- Do not claim completion or full integration until a successful build is confirmed.

## 2. 過去に確認した失敗 / Previously Observed Failures

### 2.1 Android SDK command-line tools / Android SDKコマンドラインツール

過去のログには、legacy package `tools` の導入失敗と、ライセンス処理中の `Broken pipe` が記録されている。
Previous logs recorded a failed installation of the legacy `tools` package and a `Broken pipe` during license acceptance.

原因として確認できたこと:
- `android-actions/setup-android@v3` の経路で、現在のSDK repositoryにないlegacy package `tools` が要求された実行があった。
- `yes | sdkmanager --licenses` は、sdkmanagerが入力を読み終えて先に終了すると、yes側がSIGPIPEになることがある。
- パイプ全体の終了コードだけを確認すると、sdkmanager自身の終了状態を誤判定する可能性がある。

対策:
- V8 workflowではlegacy packageを要求するsetup経路を使わず、SDK内のsdkmanagerでNDKを導入する。
- ライセンス処理では `PIPESTATUS[1]` を確認し、sdkmanager自身の終了コードを判定する。
- sdkmanager、NDK、clang++の実体を検査する。

### 2.2 V8 native link failure / V8ネイティブリンク失敗

過去のリンクログ:
```text
ld.lld: error: unknown relocation (315)
against symbol typeinfo for icu_78::...
clang++: error: linker command failed
```

確認できている事実:
- V8の静的アーカイブをAPK側のLLDでリンクする段階で、unknown relocationが発生した。
- 過去のGN引数 `android_ndk_root` は有効なGN引数ではなかった。
- キャッシュされた古い出力が再利用され、意図したツールチェーンで再コンパイルされたか確認できない状態があった。
- NDKの環境変数を設定したことだけでは、実際のコンパイルコマンドとリンクコマンドがそのNDKを使った証拠にならない。

現在の対策:
- V8 workflowでNDK `27.2.12479018` を明示的に導入する。
- GNにNDK LLVM pathを渡し、生成されたcompile commandを検査する。
- V8のGN output directoryを削除してから生成し直す。
- V8 SDKにV8 commit、NDK version、Clang version、GN argumentsを保存する。
- APK側でもGradleの `ndkVersion` を同じ値に固定する。

重要な未解決事項:
- これらはツールチェーンの取り違えを検出・抑止する対策であり、unknown relocation (315) の根本原因を証明したものではない。
- V8のcompile commandだけでなく、archive内のobject、V8側のlink command、APK側のLLD version、最初に失敗したsymbol/objectを比較する必要がある。
- APKのnative linkが成功するまでは、この問題を解決済みとしない。

追加で確認したV8 SDK build failure:
- GitHub Actions run `48334453614` の失敗ログでは、NDK `27.2.12479018` の実際のClangは `18.0.3` だった。
- V8 GN設定は `clang_base_path` をNDKへ向けていたが、GNの `clang_version` は既定値 `24` のままだった。
- V8のMetagenは `$clang_base_path/lib/clang/$clang_version/include/stddef.h` を入力として要求するため、存在しない `lib/clang/24/include/stddef.h` を探してNinjaが停止した。
- これはNDK download失敗ではなく、Clang実体とClang resource directory versionの不一致である。

修正:
- NDKの `clang++ --version` からmajor versionを取得する。
- そのmajor versionに対応する `lib/clang/<major>/include/stddef.h` の存在を先に確認する。
- GNに `clang_base_path` と `clang_version` の両方を明示する。
- 生成された `args.gn` に両方の値が反映されたことを確認してからNinjaを実行する。
- これによりMetagenのヘッダー探索失敗は防止できる見込みだが、後続のV8 compile/link成功は新しいActions runで検証する。

### 2.3 Stale SDK artifact / 古いSDK成果物の取得

過去のAPK workflowは、mainへのpush直後に最新の成功済みV8 artifactを検索していた。新しいV8 buildが実行中の場合、以前の成功runから古いSDKを取得し、次のエラーで停止した。
The APK workflow previously searched for the latest successful V8 artifact immediately after a push. If a newer V8 build was still running, it could download an older SDK and stop with this error:

```text
cat: app/src/main/cpp/third_party/v8/NDK_VERSION: No such file or directory
```

これはSDK検査の誤りではなく、artifact選択とworkflow起動順序の問題だった。
This was an artifact selection and workflow ordering problem, not a reason to weaken SDK validation.

現在の対策:
- 通常のmain pushでもAPK workflowを起動する。SDK workflow定義ファイルだけの変更ではpush起動を抑止する。
- V8またはSpiderMonkey workflowが完了した場合も、workflow_runからAPK workflowを起動する。
- workflow_runではイベント元workflowの正確なrun IDを使う。
- もう一方のSDKはmain branchの成功済みrunから取得し、Rust validatorが固定revisionとmetadataを照合する。
- 古いartifactや不完全なartifactは検証で停止させる。検査を省略して続行しない。

## 3. ビルド状態管理 / Typed Build State Management

ビルド工程の状態管理にRustを導入した。Androidアプリ本体は従来どおりGradle、CMake、Android NDKでコンパイルする。RustはCIのオーケストレーション、入力検査、状態遷移、ハッシュ記録、APK検査を担当する。Rustを導入しただけでC++ compilerやGradleを置き換えるものではない。
Rust is used for CI orchestration, input validation, state transitions, hashing, and APK inspection. Android application and native code compilation remain on Gradle, CMake, and the Android NDK. Rust does not replace the C++ compiler or Gradle.

状態遷移 / State transitions:

```text
SDK artifacts downloaded
        |
        v
SDK_VALIDATED
  - pinned V8 and Firefox revisions
  - V8 NDK version and Clang metadata
  - required headers and libraries
  - SHA-256 for every SDK file
  - source workflow run IDs
        |
        v
APK_BUILT
  - Gradle Debug build
  - Gradle Release build
  - both APK files exist
        |
        v
APK_VERIFIED
  - one application package per build type
  - required ARM64 JSC, V8, SpiderMonkey JNI libraries
  - at least one libmozjs shared library
        |
        v
Artifact upload and Release publication
```

Rust tool:
- Source: `tools/build-orchestrator/src/main.rs`
- Manifest: `tools/build-orchestrator/Cargo.toml`
- State record: `build-state.txt`
- SDK hash records are stored as `sha256.<path>=<hash>`.
- A command refuses to run if the previous state is not the exact expected state.
- The state record includes repository commit, SDK workflow run IDs, ABI, NDK version, Clang metadata, source revisions, and SDK hashes.

Commands:
```bash
cargo fmt --manifest-path tools/build-orchestrator/Cargo.toml
cargo clippy --manifest-path tools/build-orchestrator/Cargo.toml --all-targets -- -D warnings
cargo test --manifest-path tools/build-orchestrator/Cargo.toml --all-targets
cargo run --manifest-path tools/build-orchestrator/Cargo.toml -- check-docs
cargo run --release --manifest-path tools/build-orchestrator/Cargo.toml -- validate-sdks
cargo run --release --manifest-path tools/build-orchestrator/Cargo.toml -- build-apks
cargo run --release --manifest-path tools/build-orchestrator/Cargo.toml -- verify-apks
```

## 4. SDK and toolchain invariants / SDKとツールチェーンの固定条件

| Item | Required value or check |
|---|---|
| Android ABI | `arm64-v8a` |
| Android NDK | `27.2.12479018` |
| V8 revision | `89da89877128f3f42d4d44cd40779e0973588448` |
| SpiderMonkey revision | `79ef9b8f93e4522d4c0984b37e54ece74c0795d4` |
| V8 library | `libv8_monolith.a` |
| SpiderMonkey library | `libmozjs*.so` |
| JavaScriptCore | Gradle dependency and `libjsc.so` |
| APK app identity | One applicationId: `com.uefn1.browser` |

V8 SDK and APK build use the pinned NDK version. SpiderMonkey is built by Mozilla's own build system and toolchain bootstrap; its exact compiler provenance must be treated separately unless the workflow explicitly exports and validates it. Do not claim that all engine SDKs were built with an identical compiler merely because they target the same ABI.

## 5. APK verification / APK検証

The Rust verifier inspects both APK ZIP directories and requires these files in each APK:

```text
lib/arm64-v8a/libbrowser_jsc.so
lib/arm64-v8a/libjsc.so
lib/arm64-v8a/libbrowser_v8.so
lib/arm64-v8a/libbrowser_spidermonkey.so
lib/arm64-v8a/libmozjs*.so
```

この検査で証明できるのは、指定ファイルがAPK内のARM64 directoryに存在することまでである。JNIのロード、engine initialization、JavaScript execution、Webページ全体の互換性は証明しない。
This check proves that the required files are present in the APK's ARM64 directory. It does not prove JNI loading, engine initialization, JavaScript execution, or full web compatibility.

## 6. Documentation character validation / 文書文字検査

`check-docs` はこのMarkdownファイルを読み、日本語のかな・漢字、一般的な日本語句読点、ASCIIの英数字・記号以外の文字を検出して失敗する。これにより、キリル文字、ヘブライ文字などの誤混入をCIで検出する。
The `check-docs` command scans this Markdown file and rejects characters outside Japanese kana/kanji, common Japanese punctuation, and ASCII English letters, digits, and symbols. This catches accidental Cyrillic, Hebrew, and other unrelated scripts.

## 7. 検証状況 / Verification Status

この変更で実装したもの:
- Rust製の状態管理ツールを追加した。
- SDKのrevision、NDK、Clang metadata、必須ファイルを検査する処理を追加した。
- SDKファイルのSHA-256とworkflow run IDをbuild-state recordに保存する。
- SDK検証、APK build、APK検査の順序を状態遷移で制御する。
- main pushで通常のAPK buildが起動するようworkflow triggerを見直した。
- V8とSpiderMonkeyのworkflow_run完了時は、イベント元run IDからSDK artifactを取得する。
- Markdownの日本語・英語文字検査をRust toolとCIに追加した。

まだ成功を確認していないもの:
- Rust orchestratorのGitHub Actions上でのcompile、Clippy、test成功。
- V8 SDK生成の最後までの成功。
- SpiderMonkey SDK生成の最後までの成功。
- V8 static archiveのunknown relocation (315) が解消した状態でのnative link成功。
- Debug APKとRelease APKの生成、および全engine libraryの同梱。
- GitHub ReleaseへのAPK公開。
- Android実機でのJNI load、engine initialization、JavaScript execution。

したがって、現時点の状態は「パイプラインの再設計と検査コードを追加。GitHub Actionsでの再ビルド検証待ち」である。
The current status is: "Pipeline redesign and validation code added; GitHub Actions rebuild verification is pending."

## 8. 失敗時の記録項目 / Failure Record Requirements

失敗ごとに次の情報を残す:
- workflow name and run ID
- job name and step name
- repository commit SHA
- V8 and SpiderMonkey SDK run IDs
- first failing command and complete first error
- NDK, Clang, LLD, CMake, and Gradle versions
- failing object or library path
- cache hit/miss and cache key
- corrective commit SHA
- whether the retry passed

For each failure, record the workflow name and run ID, job and step, repository commit, SDK run IDs, first failing command, full first error, toolchain versions, failing object or library, cache result, corrective commit, and retry result.

## 9. 関連ファイル / Related Files

- `.github/workflows/android.yml`
- `.github/workflows/v8-android.yml`
- `.github/workflows/spidermonkey-android.yml`
- `tools/build-orchestrator/Cargo.toml`
- `tools/build-orchestrator/src/main.rs`
- `app/build.gradle`
- `app/src/main/cpp/CMakeLists.txt`


### 2.4 Clang version parsing and Rust cache discovery / Clang version抽出とRust cache探索

追加のActionsログで次の問題を確認した。
The next Actions logs exposed two additional pipeline defects.

- V8 workflowのClang version抽出で、sedの正規表現が過剰にescapeされていた。結果としてmajor versionが空になり、V8のGN生成前にstepが終了した。
- Rust cache actionはrepository rootでCargo metadataを実行し、rootにCargo.tomlがないためcache restoreに失敗した。後続のRust test自体は実行できていたが、cache actionの失敗ログと不要な処理が残っていた。

修正:
- Clang versionはgrep -oEでclang version <major>を抽出し、数値だけを取り出す方式に変更した。
- NDK Clang executableのpath表記を修正し、実行ファイルの存在を事前検査する。
- Rust orchestratorは依存crateがないため、setup-rust-toolchainの自動cacheを無効化した。Rust compile、Clippy、testは明示的なmanifest pathで引き続き実行する。

Fixes:
- Extract clang version <major> with grep -oE, then extract the numeric major version.
- Correct the NDK Clang executable path and verify that the executable exists before querying it.
- Disable automatic Rust caching because the orchestrator has no external crate dependencies and its manifest is not at repository root. Formatting, Clippy, and tests still use the explicit manifest path.

修正後のV8 workflow runでGN生成とコンパイルが進むことを確認する。Clang version抽出stepを通過しただけではV8 SDK成功とはみなさない。
The corrected V8 workflow must still prove that GN generation, compilation, and SDK packaging succeed. Passing the version extraction step alone is not a successful V8 build.


### 2.5 Host and Android compiler contamination / HostとAndroidのコンパイラ混在

最新のV8 build logで、前回のClang version修正後に別の根本原因が確認された。
The latest V8 build log exposed a second compiler configuration defect after the Clang version parsing fix.

- V8のhost toolchain `clang_x64_v8_arm64` はLinux x86_64向けのhost objectを生成する。
- `clang_base_path` をAndroid NDKのClang 18へ全体指定したため、host toolchainにもNDK Clang 18が選択された。
- V8の固定revisionが生成するhost compile flagsにはClang 24世代のオプションが含まれるため、NDK Clang 18は `-fdiagnostics-show-inlining-chain`、`-fno-lifetime-dse`、`-fno-module-local-hints`、`--crel` などを受け付けず、最初のC++ objectで停止した。

修正:
- V8の `gclient sync` が取得するChromium pinned LLVMを使う。
- `clang_base_path` と `clang_version` はChromium LLVMの実体とresource directoryから取得した値に固定する。
- NDK ClangはV8の全体コンパイラとして強制せず、Android NDK、sysroot、platform librariesの供給元として分離する。
- host x86_64とAndroid ARM64の両方のcompile commandに、Chromium pinned Clangが使われることを検査する。
- V8 SDKにはChromium Clang versionとresource directory、NDK Clang versionを別々に記録する。
- Rust build-state schemaを2に更新し、NDK ClangとV8 Chromium Clangを別フィールドで保存する。

Fixes:
- Use the Chromium-pinned LLVM toolchain fetched by `gclient sync` for V8 compilation.
- Set `clang_base_path` and `clang_version` from that actual compiler and its resource directory.
- Do not globally replace V8's compiler with the older NDK Clang. Keep the Android NDK as the source of Android sysroot and platform libraries.
- Verify that both Linux x86_64 host commands and Android ARM64 target commands use the pinned Chromium Clang.
- Record Chromium Clang and NDK Clang metadata separately in the V8 SDK.
- Bump the Rust build-state schema to version 2 and store the two compiler versions independently.

この修正はhost compileのunsupported option failureを解消するためのもの。V8 SDK生成、APK native link、unknown relocation (315) の解消は後続Actions runで別途確認する。V8 compile successを確認するまではAPK完成とみなさない。
This fix addresses the host compiler's unsupported-option failure. V8 SDK packaging, APK native linking, and the previously observed unknown relocation (315) still require separate verification in subsequent Actions runs.
