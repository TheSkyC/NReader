# Network proxy

Modified for NReader by TheSkyC (2026); see NOTICE.

NReader's network proxy setting supports following Android system settings,
direct connections, and an HTTP proxy with optional authentication. It applies
to app-owned network clients that use the shared proxy configuration provider,
including gallery/API traffic, image loading, tag feeds, downloads, update
requests, and the informational API specification check. It does not control
external applications or guarantee a common route for every Android networking
component.

Gallery browsing, reading, and account requests use the official
`nhentai.net` source. Upgrades and restored settings ignore the former
`site_mirror` value. The API settings still show the official source, and
proxy settings control the route to it.

Each new OkHttp client captures the current proxy configuration. New requests
use the selected route; requests already in progress may finish using the route
they started with. Switching the setting is not an immediate cancellation or a
privacy boundary for in-flight work. Proxy configuration changes rebuild the
main client while preserving its cookie, API authentication, rate-limit, and
dispatcher behavior. Independent clients retain their own cookies, redirect
rules, limits, and timeouts while reading the same proxy configuration.
The main client loads the stored configuration before it is first built. A
context-free client created before configuration initialization fails closed;
it does not assume system routing while the stored mode is unknown.
Proxy authentication responds only to challenges from the configured HTTP
proxy, including when a client derived from it changes its proxy. Credentials
are sent only after a Basic challenge, at most once per authentication exchange.
HTTPS destination responses cannot request proxy credentials. Forwarded HTTP
credentials are removed before HTTPS redirects or requests through another route.

WebView uses a separate process-wide AndroidX WebKit proxy override. NReader
applies that override before loading its verification pages. If the WebView
implementation cannot apply the selected route, or if the HTTP proxy requires
authentication, verification is blocked rather than loaded without a confirmed
route. A WebView override can affect other WebViews in the app process. Existing
WebView requests are not guaranteed to stop immediately when the setting
changes. If applying an override times out, subsequent verification attempts
are blocked until the pending operation completes or the app process restarts.
Closing the Activity that owns cookie verification destroys its WebView. Pending
proxy callbacks cannot start a page load after that owner has been destroyed.

Proxy settings and credentials are stored together in an AES-GCM encrypted
file under Android's no-backup files directory, with its key held by Android
Keystore. They are excluded from Android cloud backup and device transfer. The
manual settings archive exports only the `Settings` and `ScrapedTags`
SharedPreferences, so it does not contain this file or proxy credentials.
Imported settings do not change the proxy configuration. After installation on
another device, the proxy defaults to following system settings; users must
re-enter their proxy configuration.

The connection test defaults to Cloudflare's public HTTPS endpoint
`https://cp.cloudflare.com/gen` and expects exactly HTTP 204. It runs only after
the user presses Test, uses the unsaved draft, excludes account credentials and
cookies, and does not follow redirects.
Cloudflare receives the test request and the route's public source address.
Success establishes reachability to that endpoint, not download bandwidth or
availability of other sites. Its availability is outside NReader's control.
Build maintainers may override `nreaderProxyTestEndpoint` and
`nreaderProxyTestStatus` together as Gradle properties. The endpoint must be an
HTTPS URL without credentials or a fragment; the status must be an exact 2xx
response code. Supplying both properties as empty disables connection testing.
Ordinary HTTP proxy authentication does not encrypt the connection between the
device and proxy. An HTTPS destination protects its content from the proxy, but
the proxy can still observe the destination host and connection metadata.

See [device validation](network-proxy-validation.md) for measured coverage,
reproduction commands, and remaining environment checks.
