TRANSIVA CUSTOMER - SMART PERFORMANCE V9.1
Base: Transiva-custumer-main (2).zip, V9.0 build #1636.
VersionCode 113, versionName 2.9.63.

INSTALL
1. Backup / branch repository Customer V9.0.
2. Extract all contents of this ZIP into repository root, overwrite files at matching paths.
   Include hidden .github folder. Do not replace Server, Driver or Admin.
3. Commit changes to a test branch and run Build Transiva Signed Release before publishing.
4. Run manual V9.1 Runtime Compatibility workflow, review all artifacts.
5. Upload only successful signed Play AAB to an internal testing track; check Play Console
   recommendations on the new build and verify login, map, trip, local route and fare selection.
6. Do not release if release gate fails or local routing / fare differs from V9.0.

15 UPGRADE AREAS
1. AGP 9.0.1 / Gradle 9.1 / JDK17, compile/target 36; optimized resource shrink now default.
2. Activity 1.12.1, Lifecycle 2.10.0; retain Direct API23, Play API24.
3. Places 4.4.1 audit: newer major version requires separate migration; old widget component
   remains removed; SDK-level deprecated API warnings may persist.
4. Post-R8 DEX scan: separate app and SDK callers in text and JSON; fail on app calls.
5. Replace all-drawable keep with 114 explicit resources; dynamic-name audit.
6. Keep existing precise R8/JNI/runner contracts; release shrink and minification enabled.
7. Opt-in macrobenchmark and baseline-profile collector, existing profile stays untouched.
   On a suitable physical Android 13+ device, run:
   gradle :macrobenchmark:connectedPlayBenchmarkAndroidTest -PtransivaBenchmark -PtransivaLocalVerification
   Review generated profile before merging; never ship benchmark APK.
8. Warm image worker on idle after normal screen resumes; no route or tariff requests added.
9. Session/size-aware bounded image fan-out, no silent dropped task groups.
10. Memory cache limits under pressure; restore on foreground.
11. Skip redundant map padding updates; route geometry/selection not changed.
12. Bounded frame duration samples on API24+ (over 32ms, not official Android Vitals jank rate).
13. Manual API23/24/29/31/34/35/36 compatibility matrix, minified app launch and assets.
14. Same protected contracts: 74 hashes, unit tests cover local vs default fare and status.
    Real server and live Driver E2E remain mandatory staging tests before production.
15. Automatic V9.0 vs V9.1 CI performance report alongside existing release budgets.

VERIFIED LOCALLY
- 74 exact original core hashes, 10 quality checks, 114 dynamic resource candidates.
- 19 focused JVM checks (3 new fan-out + 16 existing fixture checks);
  existing local test harness, not an Android build.
- 42 performance-gate self-tests, 2 comparison/scanner fixtures.
- 11 Java files parsed with javac parser; syntax only.
- Full Gradle/AGP9, device instrumentation, R8 final bundle and benchmark were not run here.
- Play Console recommendations require the new signed AAB analysis. No claim that all warnings
  disappear or performance gains have already been measured.
- Legacy Android DSL retained for Firebase/Google services compatibility during AGP9 migration.

No Google API key, versioned credentials or keystore included. No backend changes.
