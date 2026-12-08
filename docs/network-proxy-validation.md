# Proxy validation

Modified for NReader by TheSkyC (2026); see NOTICE.

This records the December 8, 2026 development checks for the
[proxy contract](network-proxy.md). Local fixtures use synthetic credentials,
controlled HTTP CONNECT listeners, and test-only TLS certificates. They do not
establish production service availability.

## Current evidence

| Area | Observed result | Limit |
| --- | --- | --- |
| Proxy authentication | API 26 and API 37: an HTTPS origin's 407 cannot obtain proxy credentials; unsupported schemes receive no Basic response; repeated CONNECT rejection stops after one credential attempt, with no direct origin connection. | HTTP-to-HTTPS redirect isolation passed on API 37; API 26 skipped the cleartext fixture because its network policy prohibits it. |
| Credential editing | Both APIs: changing host or port with a blank password is rejected; an equivalent normalized host retains the password; the clear-authentication control removes credentials. | No real credentials are used. |
| Persistence | Both APIs: encrypted settings survive reload; a failed write preserves the committed snapshot; a failed rename raises an error; interrupted legacy `.bak` storage recovers. | No power-loss or broken-filesystem simulation. |
| Session continuity | Both APIs: a proxy-only rebuild uses a separate connection pool and retains session cookies, including cookies received by the old client after switching. | This checks the cookie jar boundary, not a live account login. |
| Process recovery | Both APIs: a running update worker is force-stopped; normal application startup reloads the saved proxy and retries the original WorkManager UUID in a new process. The host observes two CONNECT requests, closure of the old connection, and zero direct requests. | The recovery proxy deliberately returns 502; this verifies restored routing and terminal error state, not a successful resumed download. |
| WebView | API 26's installed WebView lacks proxy override support: explicit modes and stale system callbacks are blocked. API 37: direct/proxy switching, delayed callbacks, timeout blocking, and dismissal passed. Authenticated proxy verification remains blocked on both APIs. | Live concurrent site challenges and every WebView provider are not covered. |
| Verification lifecycle | API 37: Turnstile and the legacy cookie verification implementation concurrently reach the selected local proxy; changing configuration while both wait blocks their old snapshots. Destroying the cookie owner prevents delayed loading and detaches its WebView. Both APIs block the two implementations with proxy authentication. | The fixture invokes the legacy cookie interceptor directly: it currently has no production caller. CONNECT receives a deliberate 502; this is not a successful live challenge. |
| Client coverage | Earlier API 26/API 37 checks observed main/API, account, comments, Glide, tag-feed, archive, update-check and update-download traffic at controlled proxies. | Success and rejection fixtures differ by path; proxy hits do not prove production endpoint availability. |
| Backups | Manual export/restore checks preserve the active proxy and exclude proxy credentials. Local Android backup/restore on API 26/API 37 excluded the encrypted store. | Cloud transport and device-to-device transfer were not exercised. |
| Settings UI | API 26 and API 37 each passed 12 combinations: English, Simplified Chinese and Traditional Chinese, light/dark, portrait/landscape. Each input can scroll fully into view; actions remain visible; Cancel discards edited drafts. Typed passwords are masked and exposed as password fields to accessibility. | API 26 used 1.0 font scale; API 37 used 1.5. Window captures were inspected for representative layouts. This does not establish spoken TalkBack behavior, every display size, keyboard overlap, or live site availability. |

The final focused review checks passed on API 37 (eight tests). On API 26,
seven passed and one cleartext test was skipped; the password-editing case
passed after correcting the fixture's initial dialog timing. Additional WebView
checks passed on API 26 (two) and API 37 (three). Both process-recovery runs passed.

Both debug flavors compiled and packaged. Lint reported zero unfiltered errors:
199 warnings for `minApi26` (two existing baseline errors filtered), and 183
warnings for `minApi28`. The first combined lint run timed out; the focused
`minApi28` rerun completed with `--no-daemon --max-workers=2`. A Windows Gradle
unit-test invocation timed out without results and is not counted as passing.
The credential-isolation regressions were subsequently run as instrumentation
tests against Android's actual OkHttp/TLS runtime.

The presentation matrix exposed a password field initialization bug: calling
`setSingleLine` after the password input type replaced the masking transformation.
The corrected order passed the masking and accessibility checks on both APIs.
Two additional cases per API verified the final presentation fixture and saved
password retention/clearing. The fixture captures only the dialog window using
PixelCopy; it does not need the system UI automation service. Its initial
failures from locale/activity timing, asynchronous dismissal and a competing
automation service were corrected and are not counted as passes.

The final lifecycle run passed four cases on API 37 and two on API 26. Builds
and lint were rerun after the fixes; the intermediate combined lint command
timed out, followed by successful focused checks. The reported warning counts
remain 199/183, with no unfiltered errors. These fixtures use isolated
`tagbenchmark` packages and do not clear the normal or debug application's data.

## Reproduce process recovery

Use an explicitly selected local emulator's owner profile. The helper refuses
to replace existing benchmark packages. It installs isolated benchmark packages,
uses temporary `adb reverse` mappings without replacing existing mappings, and
removes only its own packages and mappings. It does not clear the normal or
debug application's data.

Build both the target and instrumentation APKs before running the helper:

```powershell
.\gradlew.bat :app:assembleMinApi26TagBenchmark :app:assembleMinApi26TagBenchmarkAndroidTest
.\scripts\test_update_proxy_process_recovery.ps1 -Flavor MinApi26 -Serial emulator-5556

.\gradlew.bat :app:assembleMinApi28TagBenchmark :app:assembleMinApi28TagBenchmarkAndroidTest
.\scripts\test_update_proxy_process_recovery.ps1 -Flavor MinApi28 -Serial emulator-5554
```

Replace the serials with the selected emulators. Observation logs are written
under ignored `app/build/proxy-recovery/`. The setup instrumentation is expected
to terminate with `Process crashed` when the host force-stops it; only the host
helper's final `PASS` establishes that the recovery assertions succeeded.
The recovery probe Activity is present only in the `tagBenchmark` build type.

The other regressions live in `app/src/androidTest/` under
`settings/ProxyCredentialIsolationTest`, `ProxyStartupDeviceTest`,
`ProxyStoreDeviceTest`, `ProxySwitchDeviceTest`, and `WebViewProxyDeviceTest`.
Use `com.theskyc.nreader.TagBenchmarkRunner` with the isolated benchmark package.
The WebView system-proxy fixture additionally requires the emulator's Android
HTTP proxy to point to its local observation port; do not include that case in
an unconfigured blanket run.

`VerificationProxyLifecycleTest` exercises the legacy cookie implementation
alongside Turnstile. `ProxyDialogPresentationTest` accepts `proxyLocale` (`en`,
`zh-CN`, `zh-TW`), `proxyDark` and `proxyLandscape` instrumentation arguments.
Its captures are stored under the test target's external files `proxy-ui/`
directory. Select font scale on a dedicated emulator before running it; the
fixture does not change the system font setting.

## Remaining environment coverage

No application-owned HTTPS diagnostic endpoint is configured. The connection
test stays unavailable and makes no diagnostic request. Physical Wi-Fi/mobile
transitions, LAN proxy deployments, packet-level DNS behavior, cloud backup,
device transfer, and live concurrent verification challenges remain unverified.
No remote-DNS or DNS-leak protection claim is made. These limitations must not
be inferred as passing from compilation or local-loopback results.
