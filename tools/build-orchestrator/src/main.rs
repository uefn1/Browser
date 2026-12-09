use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{
    collections::BTreeMap,
    env,
    fs::{self, File},
    io::{Read, Write},
    path::{Path, PathBuf},
    process::{Command, Stdio},
};

const V8_COMMIT: &str = "89da89877128f3f42d4d44cd40779e0973588448";
const FIREFOX_COMMIT: &str = "79ef9b8f93e4522d4c0984b37e54ece74c0795d4";
const NDK_VERSION: &str = "27.2.12479018";
const ABI: &str = "arm64-v8a";
const STATE_FILE: &str = "build-state.json";

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
enum Stage {
    Initialized,
    SdkValidated,
    ApkBuilt,
    ApkVerified,
}

#[derive(Debug, Serialize, Deserialize)]
struct BuildState {
    schema: u32,
    stage: Stage,
    repository_commit: String,
    v8_run_id: String,
    spidermonkey_run_id: String,
    abi: String,
    ndk_version: String,
    clang_version: String,
    v8_commit: String,
    firefox_commit: String,
    sdk_sha256: BTreeMap<String, String>,
}

impl BuildState {
    fn read() -> Result<Self, String> {
        let data = fs::read_to_string(STATE_FILE)
            .map_err(|e| format!("Cannot read {STATE_FILE}: {e}"))?;
        serde_json::from_str(&data).map_err(|e| format!("Invalid {STATE_FILE}: {e}"))
    }

    fn write(&self) -> Result<(), String> {
        let data = serde_json::to_vec_pretty(self)
            .map_err(|e| format!("Cannot serialize build state: {e}"))?;
        fs::write(STATE_FILE, data).map_err(|e| format!("Cannot write {STATE_FILE}: {e}"))
    }

    fn require(&self, expected: Stage) -> Result<(), String> {
        if self.stage != expected {
            return Err(format!(
                "Invalid build transition: current stage is {:?}, expected {:?}",
                self.stage, expected
            ));
        }
        Ok(())
    }
}

fn required_env(name: &str) -> Result<String, String> {
    env::var(name).map_err(|_| format!("Required environment variable {name} is missing"))
}

fn require_file(path: &str) -> Result<(), String> {
    let p = Path::new(path);
    if !p.is_file() || fs::metadata(p).map_err(|e| e.to_string())?.len() == 0 {
        return Err(format!("Required file is missing or empty: {path}"));
    }
    Ok(())
}

fn sha256_file(path: &Path) -> Result<String, String> {
    let mut file = File::open(path).map_err(|e| format!("Cannot open {}: {e}", path.display()))?;
    let mut hasher = Sha256::new();
    let mut buffer = [0u8; 1024 * 128];
    loop {
        let n = file.read(&mut buffer).map_err(|e| e.to_string())?;
        if n == 0 { break; }
        hasher.update(&buffer[..n]);
    }
    Ok(format!("{:x}", hasher.finalize()))
}

fn hash_tree(root: &Path, output: &mut BTreeMap<String, String>) -> Result<(), String> {
    let entries = fs::read_dir(root).map_err(|e| format!("Cannot read {}: {e}", root.display()))?;
    for entry in entries {
        let entry = entry.map_err(|e| e.to_string())?;
        let path = entry.path();
        if path.is_dir() {
            hash_tree(&path, output)?;
        } else if path.is_file() {
            let relative = path.strip_prefix(".").unwrap_or(&path);
            output.insert(relative.to_string_lossy().replace('\\', "/"), sha256_file(&path)?);
        }
    }
    Ok(())
}

fn validate_sdks() -> Result<(), String> {
    for path in [
        "app/src/main/cpp/third_party/v8/include/v8.h",
        "app/src/main/cpp/third_party/v8/lib/arm64-v8a/libv8_monolith.a",
        "app/src/main/cpp/third_party/v8/V8_COMMIT",
        "app/src/main/cpp/third_party/v8/NDK_VERSION",
        "app/src/main/cpp/third_party/v8/NDK_CLANG_VERSION",
        "app/src/main/cpp/third_party/spidermonkey/include/jsapi.h",
        "app/src/main/cpp/third_party/spidermonkey/include/js-config.h",
        "app/src/main/cpp/third_party/spidermonkey/FIREFOX_COMMIT",
    ] {
        require_file(path)?;
    }

    let v8_commit = fs::read_to_string("app/src/main/cpp/third_party/v8/V8_COMMIT")
        .map_err(|e| e.to_string())?.trim().to_owned();
    let ndk = fs::read_to_string("app/src/main/cpp/third_party/v8/NDK_VERSION")
        .map_err(|e| e.to_string())?.trim().to_owned();
    let clang = fs::read_to_string("app/src/main/cpp/third_party/v8/NDK_CLANG_VERSION")
        .map_err(|e| e.to_string())?.trim().to_owned();
    let firefox = fs::read_to_string("app/src/main/cpp/third_party/spidermonkey/FIREFOX_COMMIT")
        .map_err(|e| e.to_string())?.trim().to_owned();

    if v8_commit != V8_COMMIT {
        return Err(format!("V8 revision mismatch: expected {V8_COMMIT}, got {v8_commit}"));
    }
    if ndk != NDK_VERSION {
        return Err(format!("V8 NDK mismatch: expected {NDK_VERSION}, got {ndk}"));
    }
    if firefox != FIREFOX_COMMIT {
        return Err(format!("SpiderMonkey revision mismatch: expected {FIREFOX_COMMIT}, got {firefox}"));
    }
    if !clang.contains("clang version") && !clang.contains("Android") {
        return Err(format!("Unexpected NDK Clang metadata: {clang}"));
    }

    let sm_lib_dir = Path::new("app/src/main/cpp/third_party/spidermonkey/lib/arm64-v8a");
    let has_mozjs = fs::read_dir(sm_lib_dir).map_err(|e| format!("Cannot read {}: {e}", sm_lib_dir.display()))?
        .filter_map(Result::ok)
        .any(|e| e.file_name().to_string_lossy().starts_with("libmozjs")
            && e.path().extension().is_some_and(|x| x == "so"));
    if !has_mozjs {
        return Err("SpiderMonkey libmozjs shared library is missing".into());
    }

    let mut hashes = BTreeMap::new();
    hash_tree(Path::new("app/src/main/cpp/third_party/v8"), &mut hashes)?;
    hash_tree(Path::new("app/src/main/cpp/third_party/spidermonkey"), &mut hashes)?;

    let state = BuildState {
        schema: 1,
        stage: Stage::SdkValidated,
        repository_commit: required_env("GITHUB_SHA")?,
        v8_run_id: required_env("V8_RUN_ID")?,
        spidermonkey_run_id: required_env("SPIDERMONKEY_RUN_ID")?,
        abi: ABI.into(),
        ndk_version: ndk,
        clang_version: clang,
        v8_commit,
        firefox_commit: firefox,
        sdk_sha256: hashes,
    };
    state.write()?;
    println!("SDK_VALIDATED: ABI={ABI}, NDK={}, V8={}, SpiderMonkey={}", state.ndk_version, state.v8_commit, state.firefox_commit);
    println!("SDK file hashes recorded: {}", state.sdk_sha256.len());
    Ok(())
}

fn build_apks() -> Result<(), String> {
    let mut state = BuildState::read()?;
    state.require(Stage::SdkValidated)?;
    let workers = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(2);
    let status = Command::new("gradle")
        .args(["--no-daemon", "--parallel", "--build-cache", &format!("--max-workers={workers}"),
            "--stacktrace", ":app:assembleDebug", ":app:assembleRelease"])
        .env("GRADLE_OPTS", "-Xmx5g -XX:MaxMetaspaceSize=1g -Dorg.gradle.parallel=true -Dorg.gradle.caching=true")
        .stdin(Stdio::null())
        .status()
        .map_err(|e| format!("Could not start Gradle: {e}"))?;
    if !status.success() {
        return Err(format!("Gradle failed with status {status}"));
    }
    require_file("app/build/outputs/apk/debug/app-debug.apk")?;
    require_file("app/build/outputs/apk/release/app-release-unsigned.apk")?;
    state.stage = Stage::ApkBuilt;
    state.write()?;
    println!("APK_BUILT: Debug and Release APK files exist");
    Ok(())
}

fn verify_one_apk(path: &str) -> Result<(), String> {
    require_file(path)?;
    let output = Command::new("unzip").args(["-Z1", path]).output()
        .map_err(|e| format!("Cannot inspect APK {path}: {e}"))?;
    if !output.status.success() {
        return Err(format!("unzip failed for {path}"));
    }
    let listing = String::from_utf8_lossy(&output.stdout);
    for required in [
        "lib/arm64-v8a/libbrowser_jsc.so",
        "lib/arm64-v8a/libjsc.so",
        "lib/arm64-v8a/libbrowser_v8.so",
        "lib/arm64-v8a/libbrowser_spidermonkey.so",
    ] {
        if !listing.lines().any(|line| line == required) {
            return Err(format!("{path} is missing {required}"));
        }
    }
    if !listing.lines().any(|line| line.starts_with("lib/arm64-v8a/libmozjs") && line.ends_with(".so")) {
        return Err(format!("{path} is missing a SpiderMonkey libmozjs shared library"));
    }
    println!("APK_VERIFIED: {path}");
    Ok(())
}

fn verify_apks() -> Result<(), String> {
    let mut state = BuildState::read()?;
    state.require(Stage::ApkBuilt)?;
    verify_one_apk("app/build/outputs/apk/debug/app-debug.apk")?;
    verify_one_apk("app/build/outputs/apk/release/app-release-unsigned.apk")?;
    state.stage = Stage::ApkVerified;
    state.write()?;
    println!("APK_VERIFIED: complete single-app ARM64 package");
    Ok(())
}

fn main_result() -> Result<(), String> {
    let command = env::args().nth(1).unwrap_or_default();
    match command.as_str() {
        "validate-sdks" => validate_sdks(),
        "build-apks" => build_apks(),
        "verify-apks" => verify_apks(),
        _ => Err("Usage: browser-build-orchestrator <validate-sdks|build-apks|verify-apks>".into()),
    }
}

fn main() {
    if let Err(error) = main_result() {
        eprintln!("BUILD_ORCHESTRATOR_ERROR: {error}");
        std::process::exit(1);
    }
}
