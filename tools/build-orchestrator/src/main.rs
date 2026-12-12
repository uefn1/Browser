use std::{
    collections::BTreeMap,
    env,
    fs::{self},
    path::Path,
    process::{Command, Stdio},
};

const V8_COMMIT: &str = "89da89877128f3f42d4d44cd40779e0973588448";
const FIREFOX_COMMIT: &str = "79ef9b8f93e4522d4c0984b37e54ece74c0795d4";
const NDK_VERSION: &str = "27.2.12479018";
const ABI: &str = "arm64-v8a";
const STATE_FILE: &str = "build-state.txt";

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Stage {
    SdkValidated,
    ApkBuilt,
    ApkVerified,
}

impl Stage {
    fn as_str(self) -> &'static str {
        match self {
            Self::SdkValidated => "sdk_validated",
            Self::ApkBuilt => "apk_built",
            Self::ApkVerified => "apk_verified",
        }
    }

    fn parse(value: &str) -> Result<Self, String> {
        match value {
            "sdk_validated" => Ok(Self::SdkValidated),
            "apk_built" => Ok(Self::ApkBuilt),
            "apk_verified" => Ok(Self::ApkVerified),
            _ => Err(format!("Unknown build stage: {value}")),
        }
    }
}

#[derive(Debug)]
struct BuildState {
    stage: Stage,
    repository_commit: String,
    v8_run_id: String,
    spidermonkey_run_id: String,
    abi: String,
    ndk_version: String,
    clang_version: String,
    v8_clang_version: String,
    v8_commit: String,
    firefox_commit: String,
    sdk_sha256: BTreeMap<String, String>,
}

impl BuildState {
    fn write(&self) -> Result<(), String> {
        let mut lines = vec![
            "schema=3".to_owned(),
            format!("stage={}", self.stage.as_str()),
            format!("repository_commit={}", self.repository_commit),
            format!("v8_run_id={}", self.v8_run_id),
            format!("spidermonkey_run_id={}", self.spidermonkey_run_id),
            format!("abi={}", self.abi),
            format!("ndk_version={}", self.ndk_version),
            format!("clang_version={}", self.clang_version.replace('\n', " ")),
            format!("v8_clang_version={}", self.v8_clang_version),
            format!("v8_commit={}", self.v8_commit),
            format!("firefox_commit={}", self.firefox_commit),
        ];
        for (path, hash) in &self.sdk_sha256 {
            lines.push(format!("sha256.{path}={hash}"));
        }
        fs::write(STATE_FILE, lines.join("\n") + "\n")
            .map_err(|e| format!("Cannot write {STATE_FILE}: {e}"))
    }

    fn read() -> Result<Self, String> {
        let data = fs::read_to_string(STATE_FILE)
            .map_err(|e| format!("Cannot read {STATE_FILE}: {e}"))?;
        let mut fields = BTreeMap::new();
        let mut hashes = BTreeMap::new();
        for line in data.lines() {
            if let Some((key, value)) = line.split_once('=') {
                if let Some(path) = key.strip_prefix("sha256.") {
                    hashes.insert(path.to_owned(), value.to_owned());
                } else {
                    fields.insert(key.to_owned(), value.to_owned());
                }
            }
        }
        if fields.get("schema").map(String::as_str) != Some("3") {
            return Err("Unsupported or missing build-state schema".into());
        }
        let get = |key: &str| fields.get(key).cloned().ok_or_else(|| format!("Missing build-state field: {key}"));
        Ok(Self {
            stage: Stage::parse(&get("stage")?)?,
            repository_commit: get("repository_commit")?,
            v8_run_id: get("v8_run_id")?,
            spidermonkey_run_id: get("spidermonkey_run_id")?,
            abi: get("abi")?,
            ndk_version: get("ndk_version")?,
            clang_version: get("clang_version")?,
            v8_clang_version: get("v8_clang_version")?,
            v8_commit: get("v8_commit")?,
            firefox_commit: get("firefox_commit")?,
            sdk_sha256: hashes,
        })
    }

    fn require_stage(&self, expected: Stage) -> Result<(), String> {
        if self.stage != expected {
            return Err(format!("Invalid state transition: current={:?}, required={:?}", self.stage, expected));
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
    let output = Command::new("sha256sum").arg(path).output()
        .map_err(|e| format!("Cannot hash {}: {e}", path.display()))?;
    if !output.status.success() {
        return Err(format!("sha256sum failed for {}", path.display()));
    }
    let text = String::from_utf8_lossy(&output.stdout);
    text.split_whitespace().next().map(str::to_owned)
        .ok_or_else(|| format!("No SHA-256 output for {}", path.display()))
}

fn hash_tree(root: &Path, output: &mut BTreeMap<String, String>) -> Result<(), String> {
    let entries = fs::read_dir(root).map_err(|e| format!("Cannot read {}: {e}", root.display()))?;
    for entry in entries {
        let entry = entry.map_err(|e| e.to_string())?;
        let path = entry.path();
        if path.is_dir() {
            hash_tree(&path, output)?;
        } else if path.is_file() {
            output.insert(path.to_string_lossy().replace('\\', "/"), sha256_file(&path)?);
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
        "app/src/main/cpp/third_party/v8/SDK_SCHEMA",
        "app/src/main/cpp/third_party/spidermonkey/SDK_SCHEMA",
        "app/src/main/cpp/third_party/v8/ABI",
        "app/src/main/cpp/third_party/spidermonkey/ABI",
        "app/src/main/cpp/third_party/v8/NDK_CLANG_VERSION",
        "app/src/main/cpp/third_party/v8/V8_CLANG_VERSION",
        "app/src/main/cpp/third_party/v8/V8_CLANG_RESOURCE_DIR",
        "app/src/main/cpp/third_party/spidermonkey/include/jsapi.h",
        "app/src/main/cpp/third_party/spidermonkey/include/js-config.h",
        "app/src/main/cpp/third_party/spidermonkey/FIREFOX_COMMIT",
    ] {
        require_file(path)?;
    }

    let read_trimmed = |path: &str| -> Result<String, String> {
        fs::read_to_string(path).map(|s| s.trim().to_owned()).map_err(|e| format!("Cannot read {path}: {e}"))
    };
    let v8_commit = read_trimmed("app/src/main/cpp/third_party/v8/V8_COMMIT")?;
    let ndk = read_trimmed("app/src/main/cpp/third_party/v8/NDK_VERSION")?;
    let v8_schema = read_trimmed("app/src/main/cpp/third_party/v8/SDK_SCHEMA")?;
    let sm_schema = read_trimmed("app/src/main/cpp/third_party/spidermonkey/SDK_SCHEMA")?;
    let v8_abi = read_trimmed("app/src/main/cpp/third_party/v8/ABI")?;
    let sm_abi = read_trimmed("app/src/main/cpp/third_party/spidermonkey/ABI")?;
    let clang = read_trimmed("app/src/main/cpp/third_party/v8/NDK_CLANG_VERSION")?;
    let v8_clang = read_trimmed("app/src/main/cpp/third_party/v8/V8_CLANG_VERSION")?;
    let v8_clang_resource = read_trimmed("app/src/main/cpp/third_party/v8/V8_CLANG_RESOURCE_DIR")?;
    let firefox = read_trimmed("app/src/main/cpp/third_party/spidermonkey/FIREFOX_COMMIT")?;

    if v8_commit != V8_COMMIT {
        return Err(format!("V8 revision mismatch: expected {V8_COMMIT}, got {v8_commit}"));
    }
    if ndk != NDK_VERSION {
        return Err(format!("V8 NDK mismatch: expected {NDK_VERSION}, got {ndk}"));
    }
    if v8_schema != "2" || sm_schema != "2" {
        return Err(format!("Unsupported native SDK schema: V8={v8_schema}, SpiderMonkey={sm_schema}, expected 2"));
    }
    if v8_abi != ABI || sm_abi != ABI {
        return Err(format!("Native SDK ABI mismatch: expected {ABI}, V8={v8_abi}, SpiderMonkey={sm_abi}"));
    }
    if firefox != FIREFOX_COMMIT {
        return Err(format!("SpiderMonkey revision mismatch: expected {FIREFOX_COMMIT}, got {firefox}"));
    }
    if !clang.contains("clang version") {
        return Err(format!("Unexpected NDK Clang metadata: {clang}"));
    }
    if v8_clang.parse::<u32>().is_err() {
        return Err(format!("Unexpected V8 Chromium Clang major version: {v8_clang}"));
    }
    if !v8_clang_resource.contains(&format!("/lib/clang/{v8_clang}")) {
        return Err(format!("V8 Clang resource directory does not match version {v8_clang}: {v8_clang_resource}"));
    }

    let sm_lib_dir = Path::new("app/src/main/cpp/third_party/spidermonkey/lib/arm64-v8a");
    let has_mozjs = fs::read_dir(sm_lib_dir).map_err(|e| format!("Cannot read {}: {e}", sm_lib_dir.display()))?
        .filter_map(Result::ok)
        .any(|entry| entry.file_name().to_string_lossy().starts_with("libmozjs")
            && entry.path().extension().is_some_and(|ext| ext == "so"));
    if !has_mozjs {
        return Err("SpiderMonkey libmozjs shared library is missing".into());
    }

    let mut hashes = BTreeMap::new();
    hash_tree(Path::new("app/src/main/cpp/third_party/v8"), &mut hashes)?;
    hash_tree(Path::new("app/src/main/cpp/third_party/spidermonkey"), &mut hashes)?;

    let state = BuildState {
        stage: Stage::SdkValidated,
        repository_commit: required_env("GITHUB_SHA")?,
        v8_run_id: required_env("V8_RUN_ID")?,
        spidermonkey_run_id: required_env("SPIDERMONKEY_RUN_ID")?,
        abi: ABI.into(),
        ndk_version: ndk,
        clang_version: clang,
        v8_clang_version: v8_clang,
        v8_commit,
        firefox_commit: firefox,
        sdk_sha256: hashes,
    };
    state.write()?;
    println!("SDK_VALIDATED: ABI={ABI}, NDK={}, NDK Clang={}, V8 Clang={}, V8={}, SpiderMonkey={}", state.ndk_version, state.clang_version, state.v8_clang_version, state.v8_commit, state.firefox_commit);
    println!("SDK file hashes recorded: {}", state.sdk_sha256.len());
    Ok(())
}

fn verify_sdk_hashes(state: &BuildState) -> Result<(), String> {
    if state.abi != ABI {
        return Err(format!("Build-state ABI mismatch: expected {ABI}, got {}", state.abi));
    }
    if state.ndk_version != NDK_VERSION || state.v8_commit != V8_COMMIT || state.firefox_commit != FIREFOX_COMMIT {
        return Err("Build-state SDK provenance does not match the pinned build configuration".into());
    }
    if state.sdk_sha256.is_empty() {
        return Err("Build-state contains no SDK file hashes".into());
    }
    for (path, expected) in &state.sdk_sha256 {
        let actual = sha256_file(Path::new(path))?;
        if &actual != expected {
            return Err(format!("SDK file changed after validation: {path}"));
        }
    }
    Ok(())
}

fn build_apks() -> Result<(), String> {
    let mut state = BuildState::read()?;
    state.require_stage(Stage::SdkValidated)?;
    verify_sdk_hashes(&state)?;
    let workers = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(2);
    let worker_arg = format!("--max-workers={workers}");
    let status = Command::new("gradle")
        .args(["--no-daemon", "--parallel", "--build-cache", &worker_arg,
            "--stacktrace", ":app:assembleRelease"])
        .env("GRADLE_OPTS", "-Xmx5g -XX:MaxMetaspaceSize=1g -Dorg.gradle.parallel=true -Dorg.gradle.caching=true")
        .stdin(Stdio::null())
        .status()
        .map_err(|e| format!("Could not start Gradle: {e}"))?;
    if !status.success() {
        return Err(format!("Gradle failed with status {status}"));
    }
    require_file("app/build/outputs/apk/release/app-release-unsigned.apk")?;
    state.stage = Stage::ApkBuilt;
    state.write()?;
    println!("APK_BUILT: unsigned Release APK exists");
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
    state.require_stage(Stage::ApkBuilt)?;
    verify_sdk_hashes(&state)?;
    verify_one_apk("app/build/outputs/apk/release/app-release-unsigned.apk")?;
    state.stage = Stage::ApkVerified;
    state.write()?;
    println!("APK_VERIFIED: complete single-app unsigned ARM64 package");
    Ok(())
}

fn check_docs() -> Result<(), String> {
    let path = "docs/APK_BUILD_ERROR_REPAIR.md";
    let content = fs::read_to_string(path).map_err(|e| format!("Cannot read {path}: {e}"))?;
    let mut violations = Vec::new();
    for (line_index, line) in content.lines().enumerate() {
        for ch in line.chars() {
            let code = ch as u32;
            let allowed = ch.is_ascii()
                || (0x3000..=0x303F).contains(&code)
                || (0x3040..=0x309F).contains(&code)
                || (0x30A0..=0x30FF).contains(&code)
                || (0x3400..=0x4DBF).contains(&code)
                || (0x4E00..=0x9FFF).contains(&code)
                || (0xF900..=0xFAFF).contains(&code)
                || (0xFF00..=0xFFEF).contains(&code);
            if !allowed { violations.push(format!("line {}: U+{code:04X} ({ch})", line_index + 1)); }
        }
    }
    if !violations.is_empty() { return Err(format!("Non-Japanese/non-English characters found in {path}:\n{}", violations.join("\n"))); }
    println!("DOCS_CHARSET_OK: {path} contains only Japanese/English characters and standard punctuation");
    Ok(())
}
fn run() -> Result<(), String> {
    match env::args().nth(1).as_deref() {
        Some("validate-sdks") => validate_sdks(),
        Some("build-apks") => build_apks(),
        Some("verify-apks") => verify_apks(),
        Some("check-docs") => check_docs(),
        _ => Err("Usage: browser-build-orchestrator <validate-sdks|build-apks|verify-apks|check-docs>".into()),
    }
}

fn main() {
    if let Err(error) = run() {
        eprintln!("BUILD_ORCHESTRATOR_ERROR: {error}");
        std::process::exit(1);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn stage_parser_accepts_only_known_states() {
        assert_eq!(Stage::parse("sdk_validated").unwrap(), Stage::SdkValidated);
        assert_eq!(Stage::parse("apk_built").unwrap(), Stage::ApkBuilt);
        assert!(Stage::parse("published").is_err());
    }

    #[test]
    fn state_transition_requires_exact_predecessor() {
        let state = BuildState {
            stage: Stage::SdkValidated,
            repository_commit: "commit".into(),
            v8_run_id: "1".into(),
            spidermonkey_run_id: "2".into(),
            abi: ABI.into(),
            ndk_version: NDK_VERSION.into(),
            clang_version: "clang version test".into(),
            v8_clang_version: "24".into(),
            v8_commit: V8_COMMIT.into(),
            firefox_commit: FIREFOX_COMMIT.into(),
            sdk_sha256: BTreeMap::new(),
        };
        assert!(state.require_stage(Stage::SdkValidated).is_ok());
        assert!(state.require_stage(Stage::ApkBuilt).is_err());
    }
}
