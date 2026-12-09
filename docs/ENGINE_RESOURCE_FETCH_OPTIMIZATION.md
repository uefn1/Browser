# Engine resource acquisition and build acceleration

## Goals

Reduce repeated downloads for the single Android application while keeping engine revisions pinned and preserving fail-closed APK checks.

## V8

- Cache the pinned V8 checkout, DEPS working tree, GN/Ninja output and depot_tools under a revision-specific Actions cache.
- Reuse the checkout when the pinned commit is already present; fetch only when it is missing.
- Run `gclient sync --no-history --jobs=8` so independent DEPS fetches can overlap.
- Build with the runner's available CPU count rather than a fixed two jobs.
- The first run for a new V8 revision is still a cold download and full build. Subsequent runs can reuse the cached checkout and build output.

## SpiderMonkey

- Cache the pinned Firefox source checkout, SpiderMonkey object directory and mozbuild Android toolchain state.
- Reuse the pinned commit when already present; fetch only if the cached checkout does not contain it.
- Reuse the object directory for incremental `mach build`.
- Set `MOZ_MAKE_FLAGS` from `nproc` instead of fixed `-j2`.
- The first run still needs to bootstrap/download the Android toolchain and compile the engine. Cache restoration accelerates later runs.

## Correctness and cache invalidation

- Cache keys include OS and the exact pinned upstream revision.
- A revision change creates a new primary cache key; a prefix restore is only an optimization, and Git checkout still pins the exact commit.
- The APK workflow continues to require both V8 and SpiderMonkey SDK artifacts and verifies all three JS engine libraries in the same APK.
- Missing headers or native libraries must fail the build; cache hits never bypass SDK or APK validation.
- Separate engine workflows produce SDK artifacts only. The installable product remains one Android app and one APK.

## Expected impact

- **Cold run:** small overhead from setting up cache actions; source/toolchain acquisition and compilation still required.
- **Warm run:** avoids most repeated source and toolchain downloads; incremental compilation rebuilds only changed targets.
- Exact speedup depends on cache hit rate, cache size, GitHub runner availability and upstream build-system invalidation. No fixed time reduction is promised.

## Monitoring

Compare the durations of the cache restore, source sync/bootstrap, compile and artifact upload steps in GitHub Actions. If cache restore/save becomes slower than source acquisition, narrow cached paths rather than disabling correctness checks.

## Git clone acceleration

- V8 and depot_tools clones use shallow history (`--depth=1`), no tags, one branch and partial blob filtering. The V8 pinned revision is fetched directly at depth one if it is not present in the restored checkout.
- SpiderMonkey fetches only the pinned Firefox commit at depth one with blob filtering and no tags. The partial-clone promisor/filter configuration is retained for later lazy blob retrieval.
- All Git network operations use protocol v2 where supported.
- Browser workflow checkouts use `fetch-depth: 1` and do not persist checkout credentials.
- These options reduce commit history, tag and initially transferred blob data. A full source tree still has to be materialized for compilation, so they do not eliminate the first full source download.
