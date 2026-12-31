# Signed tag feed manifests

NReader modifications by TheSkyC (2026); see NOTICE.

The catalog and translation feeds use signed `manifest.json` files. Each file
is a UTF-8 JSON envelope limited to 64 KiB with exactly three fields: integer
`schemaVersion` equal to 2, `manifest` containing standard padded Base64 of the
exact embedded manifest bytes, and `signature` containing standard padded
Base64 of a DER-encoded ECDSA signature. Duplicate, missing, unknown, and
non-canonical Base64 fields are invalid. The envelope version is independent
of the embedded schema: [catalog](tag-distribution.md) v1 and
[translations](tag-translation-distribution.md) v2.

The signature is SHA256withECDSA using a P-256 key. Its input is the UTF-8
bytes `NReader tag catalog manifest v2\n` for a catalog or
`NReader tag translation manifest v2\n` for translations, followed by the exact
embedded manifest bytes. The domain prefix prevents reuse across feed types.
The app verifies the signature before parsing or using the embedded manifest
and never falls back to unsigned data. Payload URLs use the fixed sibling names
`catalog.json` and `<locale>.json`; manifest size and SHA-256 checks still apply.

Catalog and translation URLs are configured by the app build. A public feed
must be served from the configured HTTPS origin without redirects or account
credentials. A signed old manifest can still be replayed on first installation,
and this format does not prevent key compromise. Installed revisions cannot be
replaced with lower revisions. Replacing a lost or compromised key requires a
trusted app update containing the replacement public key. Keep a secure backup
of the signing key and restrict access to the publisher.

## Publishing

The **Publish Signed Tag Feeds** GitHub Actions workflow stages the checked-in
signed feeds, builds the catalog and locale packs from reviewed repository
inputs, validates every payload, signs changed manifests with the
`NREADER_FEED_SIGNING_KEY` Actions secret, verifies the resulting signatures,
and publishes the fixed-name payloads and signed pointers in one commit.
Unchanged manifests retain their signatures. The workflow runs after relevant
changes on `main` and can be started manually. A failed validation or signing
step does not publish. If inputs change concurrently or push retries are
exhausted, rerun the workflow against the current `main`.

For manual recovery, first verify the staged feeds:

```powershell
python -m scripts.verify_tag_feed --catalog-feed feed/catalog `
  --translation-feed feed/translations
```

Then use `scripts.publish_signed_tag_feeds` with the signing key supplied
through the `NREADER_FEED_SIGNING_KEY` environment variable. The tool checks
that key against the public key embedded in the app, signs changed manifests,
and verifies both signatures before returning. Do not place the private key in
the repository or command history. Publish both feed directories together.
