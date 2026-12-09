# APKビルドエラー修正手順

最終更新: 2026-12-10

## 1. 目的と前提

この手順は、Android APKビルド時に発生したV8 SDK生成エラーおよびネイティブリンクエラーを切り分け、再発を防止するためのもの。

必須条件:

- Androidアプリは**1つ בלבד**とする。V8、JavaScriptCore、SpiderMonkeyは同じアプリ内のネイティブライブラリとして同梱する。
- ABIは現行構成では `arm64-v8a` を対象とする。
- V8 SDKとAPK側でAndroid NDKのバージョンを一致させる。
- 部分的なエンジン構成でAPKを成功扱いにしない。
- エミュレーターによるテストは実施しない。ビルド・パッケージ検証と実機検証を区別する。
- APKの生成、全エンジンの同梱、Releaseへのアップロードを個別に検証する。

## 2. 発生したエラーと原因

### 2.1 Android SDKのlegacy packageエラー

過去のログ:

```text
sdkmanager tools
Warning: Failed to find package 'tools'
Error: sdkmanager failed with exit code 1
```

原因:

- `android-actions/setup-android@v3` の実行経路で、現在のSDKリポジトリに存在しないlegacy package `tools` の導入が試みられた。
- この段階ではV8のコンパイルは開始されていない。

対応方針:

- このV8ワークフローではlegacy package `tools` を要求するセットアップ経路を使わない。
- 既存のAndroid SDKに含まれる `sdkmanager` を直接使用して必要なNDKを導入する。
- SDKルート、sdkmanager、NDKの実体を検査してから次のステップへ進む。

現在のワークフローに実装済みの方式:

```bash
set -euo pipefail
SDK_ROOT="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
SDKMANAGER="$(find "$SDK_ROOT/cmdline-tools" -type f -name sdkmanager -print | sort -V | tail -1)"
test -x "$SDKMANAGER"

yes | "$SDKMANAGER" --sdk_root="$SDK_ROOT" --licenses >/dev/null
"$SDKMANAGER" --sdk_root="$SDK_ROOT" "ndk;27.2.12479018"

NDK_ROOT="$SDK_ROOT/ndk/27.2.12479018"
test -x "$NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin/clang++"

echo "ANDROID_NDK_ROOT=$NDK_ROOT" >> "$GITHUB_ENV"
echo "ANDROID_NDK_HOME=$NDK_ROOT" >> "$GITHUB_ENV"
```

確認事項:

- `ANDROID_HOME` が存在しない場合のフォールバック先が実在すること。
- `cmdline-tools` 配下から取得したsdkmanagerが実行可能であること。
- NDKのclang++が存在し、バージョン表示に成功すること。
- ライセンス同意やNDK導入に失敗した場合は、後続処理へ進まず失敗させること。

### 2.2 V8とAPK側リンカーのRelocation不一致

過去のログ:

```text
ld.lld: error: unknown relocation (315)
against symbol typeinfo for icu_78::...
clang++: error: linker command failed
ninja: build stopped: subcommand failed.
```

原因の整理:

- V8の静的ライブラリ内のオブジェクトをAPK側のリンカーが処理できず、リンクに失敗した。
- 以前のGN引数 `android_ndk_root` はV8側で有効な引数として認識されていなかった。
- ビルドキャッシュから古い生成物が復元され、意図したNDKでの再コンパイルになっていない可能性があった。
- したがって、NDKの環境変数を設定しただけでは同一ツールチェーンでのビルドを保証できない。

対応方針:

1. V8ビルドで使用するNDKを明示的に導入する。
2. V8のGN設定でNDK内のLLVM/Clangパスを指定する。
3. GN生成物のコンパイルコマンドに、指定したNDKのclang++が使われていることを検査する。
4. V8の出力ディレクトリを削除してクリーンビルドする。
5. 生成された静的ライブラリをAPK側のリンカーでリンクできるか確認する。
6. 失敗した場合は、エラーを出したオブジェクト/アーカイブとツールチェーン情報を保存して原因を絞る。

現在のワークフローに実装済みのGN設定例:

```bash
NDK_LLVM="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64"

rm -rf out.gn/android_arm64.release

GN_ARGS="$(cat <<EOF
is_debug=false
target_os="android"
target_cpu="arm64"
v8_target_cpu="arm64"
is_component_build=false
v8_monolithic=true
v8_use_external_startup_data=false
symbol_level=0
clang_base_path="$NDK_LLVM"
clang_use_chrome_plugins=false
EOF
)"

gn gen out.gn/android_arm64.release --args="$GN_ARGS"
```

GN生成後の検査:

```bash
grep -F "$NDK_LLVM" out.gn/android_arm64.release/args.gn

ninja -C out.gn/android_arm64.release -t commands v8_monolith \
  > out.gn/android_arm64.release/compile-commands.txt

grep -F "$NDK_LLVM/bin/clang++" \
  out.gn/android_arm64.release/compile-commands.txt >/dev/null
```

注意:

- GN引数名を推測して追加しない。必ず `gn args <out-dir> --list` で有効性を確認する。
- `clang_base_path` の指定だけで、リンク時の全ツールチェーン整合性が保証されたと判断しない。
- compile command、link command、NDK/Clangバージョン、V8コミットを記録する。
- Relocationエラーが続く場合、エラーに出たオブジェクトを特定し、V8側のコンパイラ・リンカー・ターゲット設定とAPK側NDK/CMake設定を比較する。
- 原因を確認せずに警告抑制、リンクエラー無視、該当ライブラリ除外を行わない。

### 2.3 キャッシュによる古いV8生成物の再利用

確認された兆候:

```text
ninja: no work to do.
```

これは単独では異常ではないが、NDKやGN設定を変更した直後に表示された場合、意図した再ビルドが行われていない可能性がある。

対応:

- NDKまたは主要なGN設定を変更した場合はV8出力ディレクトリを削除する。
- キャッシュキーにV8コミットとNDK世代を含める。
- 古いキャッシュは復元キーで利用しても、コンパイル出力をそのまま信用しない。
- SDKにV8コミット、NDKバージョン、Clangバージョン、GN引数を保存する。

## 3. V8 SDKのビルド手順

1. Ubuntuランナーで依存パッケージを導入する。
2. depot_toolsを取得またはキャッシュから復元する。
3. 指定コミットのV8ソースをチェックアウトする。
4. `gclient sync --no-history --jobs=16` で依存ソースを同期する。
5. Android NDK 27.2.12479018を導入する。
6. NDKのclang++が利用可能であることを確認する。
7. V8のGN出力ディレクトリを削除する。
8. Android ARM64向けにGNを生成する。
9. compile commandに指定NDKのclang++が含まれることを検証する。
10. `ninja -j"$(nproc)" v8_monolith` でビルドする。
11. `libv8_monolith.a` とヘッダーをSDKディレクトリに配置する。
12. V8コミット、NDKバージョン、Clangバージョン、GN引数をSDKに保存する。
13. SDK artifactをアップロードする。

生成物の最低限の検査:

```bash
test -s out.gn/android_arm64.release/obj/libv8_monolith.a
test -s dist/v8-android-arm64/include/v8.h
test -s dist/v8-android-arm64/lib/arm64-v8a/libv8_monolith.a
```

## 4. APK側のSDK取得と検査

APKワークフローは、V8 SDKビルドの成功完了イベントを起点として実行する。mainへの通常pushだけではAPKビルドを開始せず、V8ビルドが完了する前に古い成功済みV8 SDKを取得する競合を防ぐ。workflow_runイベントでは検索で「最新成功run」を推測せず、イベント元のV8 run IDをそのままartifact取得に使用する。タグpushと手動実行では、成功済みV8 runから取得する。SpiderMonkey SDKは成功済みの最新runから取得し、必須ヘッダー・共有ライブラリを検証する。

V8 SDKについて確認する項目:

- `include/v8.h` が存在する。
- `lib/arm64-v8a/libv8_monolith.a` が存在する。
- SDK内の `V8_COMMIT` が指定コミットと一致する。
- `NDK_VERSION` が `27.2.12479018` と一致する。
- `NDK_CLANG_VERSION` が存在する。

SpiderMonkey SDKについて確認する項目:

- `include/jsapi.h` が存在する。
- 生成ヘッダー `include/js-config.h` が存在する。
- `lib/arm64-v8a/` に `libmozjs*.so` が存在する。
- `js-config.h` がSDK内の別階層にある場合、APK側で所定位置へ正規化する。

JSCについても、Gradle依存関係とJNIライブラリの双方がAPKに含まれることを検査する。

SDKが1つでも欠けている場合はAPKのビルドを開始しない。部分構成APKを正常成果物としてReleaseに公開しない。

## 5. APKのビルドとパッケージ検査

ビルド:

```bash
WORKERS="$(nproc)"
gradle --no-daemon --parallel --build-cache \
  --max-workers="$WORKERS" --stacktrace \
  :app:assembleDebug :app:assembleRelease
```

APKに必要なネイティブライブラリ:

```text
lib/arm64-v8a/libbrowser_jsc.so
lib/arm64-v8a/libjsc.so
lib/arm64-v8a/libbrowser_v8.so
lib/arm64-v8a/libbrowser_spidermonkey.so
lib/arm64-v8a/libmozjs*.so
```

DebugとReleaseの両方で、上記の全ライブラリが同じアプリAPKに存在することを確認する。

```bash
for apk in \
  app/build/outputs/apk/debug/app-debug.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk
do
  test -s "$apk"
  unzip -l "$apk" | grep -q "lib/arm64-v8a/libbrowser_jsc.so"
  unzip -l "$apk" | grep -q "lib/arm64-v8a/libjsc.so"
  unzip -l "$apk" | grep -q "lib/arm64-v8a/libbrowser_v8.so"
  unzip -l "$apk" | grep -q "lib/arm64-v8a/libbrowser_spidermonkey.so"
  unzip -l "$apk" | grep -Eq "lib/arm64-v8a/libmozjs[^/]*\.so"
done
```

これらの検査はAPK内へのファイル同梱を確認するものであり、Android上でのJNIロードやJavaScript実行成功を証明するものではない。

## 6. GitHub Actionsの完了条件

次のすべてが成功した場合に限り、APKビルド成功とする。

- [ ] V8 SDK生成ワークフローが成功している。
- [ ] SpiderMonkey SDK生成ワークフローが成功している。
- [ ] APKワークフローが両方の最新成功SDKを取得している。
- [ ] 全SDKのコミット、NDK、ヘッダー、ライブラリ検査が成功している。
- [ ] Debug APKとRelease APKのビルドが成功している。
- [ ] 両APKにJSC、V8、SpiderMonkeyの必要ライブラリが存在する。
- [ ] APK artifactのアップロードが成功している。
- [ ] GitHub ReleaseへのAPKアップロードが成功している。

エミュレーター検証は行わない。実機検証が未実施の場合は「APK生成・同梱検証済み、実機動作未確認」と明記する。

## 7. 失敗時の調査フロー

```text
V8 SDK workflow
  |
  +-- NDK setup failed
  |     -> SDK_ROOT / sdkmanager / package repository / licenseを確認
  |
  +-- GN generation failed
  |     -> GN args、V8 revision、NDK pathを確認
  |
  +-- Compile failed
  |     -> compile command、Clang version、対象ABI、依存ソースを確認
  |
  +-- SDK packaging failed
        -> libv8_monolith.a、include、metadataを確認

APK workflow
  |
  +-- SDK download/validation failed
  |     -> 最新成功run、artifact名、SDK metadataを確認
  |
  +-- CMake/native link failed
  |     -> 最初の linker error、対象archive/object、NDK/LLD versionを確認
  |
  +-- Gradle failed
  |     -> 最初の根本エラーとstacktraceを確認
  |
  +-- APK verification failed
  |     -> APK内のABI別ライブラリ一覧を確認
  |
  +-- Release upload failed
        -> artifact、tag、GH_TOKEN権限を確認
```

調査では、ログの最後のエラーだけでなく、最初に発生したエラーを根本原因として追跡する。失敗したrun ID、commit SHA、job名、最初のエラー、修正内容を記録する。

### 4.1 APKとV8ワークフローの起動順序

発生したログ:

```text
cat: app/src/main/cpp/third_party/v8/NDK_VERSION: No such file or directory
Process completed with exit code 1.
```

原因:

- APKワークフローがmainへのpushで即時起動していた。
- その時点で新しいV8 SDKビルドはまだ実行中だった。
- APK側は最新の成功済みV8 runを検索したため、過去のSDK artifact（NDK_VERSIONを含まない旧形式）を取得した。
- ファイル検査自体は正しく、欠落したメタデータを見逃さず停止していた。

修正:

- mainへの通常pushによるAPKの早期起動を停止。
- V8 SDKワークフローの成功完了イベントをAPKビルドの起点に変更。
- workflow_runイベントでは、イベント元のrun IDを使って同じrunのV8 artifactを取得する。
- SpiderMonkey完了イベント単独ではAPKを起動しない。
- タグpushと手動実行は従来どおり利用可能とし、手動・タグの場合は成功済みV8 SDKを取得する。
- SDKメタデータ検査は維持し、古い不完全なSDKを成功扱いにしない。

### 4.2 sdkmanagerライセンス処理のpipefail

V8ワークフローでは `set -euo pipefail` のもとで `yes | sdkmanager --licenses` をそのまま実行すると、sdkmanager側が正常終了してもyesがSIGPIPEで終了し、パイプ全体が失敗扱いになる場合がある。

修正後は `PIPESTATUS[1]` でsdkmanager自身の終了コードを確認し、yes側のSIGPIPEを誤ってビルド失敗と判定しない。

## 8. 現在の対応状況

この文書作成時点でワークフローに反映されている対策:

- [x] V8ビルドでlegacy `setup-android` 経路を避け、sdkmanagerからNDKを導入する。
- [x] NDK 27.2.12479018のclang++実体を検査する。
- [x] V8のGN設定にNDK LLVMパスを指定する。
- [x] V8出力ディレクトリを削除してクリーンビルドする。
- [x] V8のcompile commandに指定NDKのclang++が含まれるか検査する。
- [x] APK側でV8とSpiderMonkeyのSDK必須ファイルを検査する。
- [x] APKに3エンジンのネイティブライブラリが存在するか検査する。

未確認・継続確認が必要な項目:

- [ ] 新しいV8 SDKビルドが最後まで成功し、artifactをアップロードできること。
- [ ] V8の静的ライブラリがAPK側のLLDでRelocationエラーなくリンクできること。
- [ ] SpiderMonkeyを含むネイティブリンクとAPK生成が成功すること。
- [ ] Debug/Release双方の完全な単一APKが生成され、Releaseへ公開されること。
- [ ] Android実機で各JNIエンジンのロード・初期化・実行を確認すること。

**重要:** ワークフローに修正が存在することと、ビルドが成功したことは別である。成功runとAPK内ライブラリ検査を確認するまでは、修正完了・完全統合済みと表現しない。

## 9. 関連ファイル

- `.github/workflows/v8-android.yml`
- `.github/workflows/spidermonkey-android.yml`
- `.github/workflows/android.yml`
- `app/src/main/cpp/CMakeLists.txt`
- `docs/V8_BUILD_PIPELINE.md`
- `docs/ENGINE_INTEGRATION_STATUS.md`
