# Security Summary

**Reviewed Files**: 36
**Issues Resolved**: 12

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Plaintext Local Storage | `app/src/main/java/com/sdmusic/app/data/library/UserLibraryRepository.kt` | 260 | Offline library JSON (`library_v1.json`) containing playlists, liked tracks, listening history, and local paths was saved in plaintext. | High | Fixed | Encrypted library JSON at rest with hardware-backed Android Keystore AES-256-GCM (`LocalDataCipher`) while preserving automatic migration for existing plaintext files. |
| Plaintext Shared Preferences | `app/src/main/java/com/sdmusic/app/data/firestore/ListenTogetherSessionStore.kt`, `PlaybackSessionStore.kt`, `AppUpdateManager.kt`, `MusicPreferencesRepository.kt` | 30 | Active Listen Together room state, playback queues/modes, pending APK update metadata, and service flags were stored unencrypted in `SharedPreferences`. | High | Fixed | Encrypted all sensitive preference entries with Android Keystore AES-256-GCM (`LocalDataCipher`) with seamless legacy migration on read. |
| Missing Root, Emulator & Debugger Gate | `app/src/main/java/com/sdmusic/app/core/security/RuntimeSecurityGuard.kt`, `MainActivity.kt`, `FirebaseAuthClient.kt` | 54 | Release builds continued executing normally and allowed Google Sign-In when run on rooted devices, emulators, debuggers, or tampered `FLAG_DEBUGGABLE` builds. | High | Fixed | Added `RuntimeSecurityGuard` posture checks blocking app access via `SecurityRestrictedScreen` and disabling Google Sign-In in release builds when root, emulator, debugger, or debug-flag tampering is detected. |
| Missing Server/Update SSL Pinning | `app/src/main/res/xml/network_security_config.xml` | 10 | First-party Cloudflare Worker API and GitHub release endpoints lacked certificate pinning, while third-party trust handling needed explicit clear-text denial. | Medium | Fixed | Added SPKI SHA-256 `<pin-set>` pinning specifically for `*.workers.dev` backend hosts and `api.github.com` / `github.com`, keeping `cleartextTrafficPermitted="false"` without breaking third-party media CDNs. |
| Backup & Debug Log Leaks | `app/src/main/res/xml/backup_rules.xml`, `data_extraction_rules.xml`, `proguard-rules.pro` | 1 | Android cloud backup/device transfer could export local files and preferences; R8 release builds retained verbose `Log.d`/`Log.i` diagnostics. | Medium | Fixed | Excluded local directories and preference stores from Android backup/extraction rules and stripped verbose/debug/info logs via R8 `-assumenosideeffects`. |
| PII & UID Leakage in Error Logs | `app/src/main/java/com/sdmusic/app/data/firestore/FirestoreErrorHandler.kt` | 24 | Raw Firebase user paths (`users/<uid>`) and error telemetry were logged unconditionally, even in release builds. | Medium | Fixed | Redacted `users/<uid>` segments to `users/<redacted>`, omitted user email/provider metadata, and gated `Log.e` behind `BuildConfig.DEBUG`. |
| Local File Path Confinement | `app/src/main/java/com/sdmusic/app/data/library/OfflineDownloadManager.kt`, `AppUpdateManager.kt` | 91 | Persisted file paths (`localPath` and `apk_path`) were opened without canonical directory boundary verification. | Medium | Fixed | Enforced canonical path confinement strictly inside `filesDir` (for audio files) and `filesDir/updates/*.apk` (for downloaded app updates), plus HTTPS validation on download URLs. |
| Hardcoded Runtime Config | `src/routes/config.ts`, `app/src/main/java/com/sdmusic/app/core/config/RuntimeConfigManager.kt` | 1 | Runtime URLs and version gating relied solely on client build constants rather than validated server delivery. | Low | Fixed | Added `GET /api/config` on the Worker server and `RuntimeConfigManager` on the client to fetch, HTTPS-validate, and Keystore-encrypt cached configuration (never exposing `LASTFM_API_KEY`). |
| Server-Side Redirect SSRF | `src/services/streaming.ts` | 151 | `probeStreamCandidate` used automatic `redirect: "follow"`, allowing an allowed upstream host returning HTTP 302 to redirect fetches to arbitrary or internal targets. | High | Fixed | Switched to `redirect: "manual"` with a bounded 3-hop loop validating every redirect target URL with `isAllowedProxyUrl()` before issuing each request. |
| Unvalidated Listen Together Participants & Non-HTTPS URLs | `firestore.rules` | 163 | `participants[1..7]` were unvalidated in Firestore rules, guests could alter host participant entry `participants[0]`, track/room URLs accepted `http://`/`javascript:`, and `global_track_health` retraction allowed mutating `title`/`artist`. | High | Fixed | Locked `participants[0]` immutability on guest updates, validated per-slot participant UIDs/roles/lengths under Firestore's expression budget, enforced `isValidHttpsOrEmpty` on URLs, and froze metadata fields on vote retraction. |
| Server Error & Env Leakage | `main.ts`, `src/routes/info.ts`, `stream.ts`, `search.ts`, `response.ts` | 54 | Unhandled/upstream errors echoed raw messages or `LASTFM_API_KEY` env var names, query params lacked length/control-char bounds, and error responses lacked hardening headers. | Medium | Fixed | Returned generic error messages, bounded/sanitized query parameters, enforced `nosniff`/`no-referrer`/`no-store` on error responses. |
| Unused Root Artifacts & Secret Exclusions | `.gitignore` | 1 | Unused device screenshots, duplicate root CI workflow (`auto-release.yml`), and missing secret patterns cluttered the repository root. | Low | Fixed | Deleted the 6 screenshot JPGs and `auto-release.yml` from repo root and expanded `.gitignore` to exclude `.env*`, service-account JSONs, and signing/build artifacts. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| Google Sign-In & Owner Access Control | `firestore.rules`, `app/src/main/java/com/sdmusic/app/data/auth/FirebaseAuthClient.kt` | Authentication uses Google Sign-In via Jetpack Credential Manager exclusively; Firestore `users/{uid}/*` subcollections strictly verify `request.auth != null && request.auth.uid == userId`, with per-field schema and immutable `createdAt`/`userId` enforcement. |
| Private External API Keys | `src/routes/info.ts`, `src/routes/config.ts`, `wrangler.toml` | `LASTFM_API_KEY` remains strictly inside Cloudflare Worker `env` bindings and is never shipped in client source code or returned from `/api/config`. |
| Media Proxy Access Control | `src/routes/stream.ts`, `src/services/streaming.ts` | `/api/proxy` enforces strict HTTPS-only allowlisted media domains, rejects IP literals, credentials in URLs, localhost/internal hosts, and validates upstream `Content-Type`. |
| Web/Cloudflare Security Headers | `src/helpers/response.ts` | Sets `X-Content-Type-Options: nosniff`, `Referrer-Policy: no-referrer`, and `Cache-Control: no-store, max-age=0` on HTTP error responses. |

---

## PoC Verification

### 1. Upstream Redirect SSRF in Media Stream Probing
| Field | Value |
|---|---|
| Issue Type | Server-Side Request Forgery via HTTP Redirect |
| Impact | High |
| Affected File | `src/services/streaming.ts:151` |
| Test Scenario | An allowlisted upstream stream candidate responds with `HTTP 302 Found` and `Location: http://169.254.169.254/latest/meta-data/`. |

#### How It Was Fixed
Replaced automatic `redirect: "follow"` in `probeStreamCandidate` with `redirect: "manual"` and explicit per-hop validation through `isAllowedProxyUrl()` up to 3 hops.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | `probeStreamCandidate` validates initial URL with `isAllowedProxyUrl(currentUrl)` | Allowed CDN passes initial gate |
| 2 | Fetch runs with `redirect: "manual"` (`streaming.ts:161`) and returns HTTP `302` | Does not auto-follow redirect target |
| 3 | Loop resolves `currentUrl = new URL(location, currentUrl).toString()` and re-checks `isAllowedProxyUrl` (`streaming.ts:155`) | `http://` scheme and IPv4 `169.254.169.254` fail `isAllowedProxyUrl` |
| 4 | Returns `{ ok: false, status: 403 }` immediately | **Handled Safely** |

#### Conclusion
**Fix Verified** - Multi-hop redirects to non-HTTPS, private IP, or non-allowlisted hosts are blocked before any secondary HTTP request is sent.

---

### 2. Listen Together Guest Host-Entry Tampering & Non-HTTPS Track URLs
| Field | Value |
|---|---|
| Issue Type | Broken Authorization & Scheme Validation in Security Rules |
| Impact | High |
| Affected File | `firestore.rules:163`, `firestore.rules:533` |
| Test Scenario | Guest `bob_456` submits an update on `listen_together_rooms/{roomCode}` modifying `participants[0]` display name or injecting `role: "admin"`, or authenticated user writes `thumbnail: "javascript:alert(1)"`. |

#### How It Was Fixed
Added `isValidHttpsOrEmpty` checks across track/audio/room documents, flattened per-slot `isValidHostEntry` / `isValidGuestSlot` validation under Firestore's expression budget, and enforced `incoming().participants[0] == existing().participants[0]` on guest updates.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Guest update reaches `listen_together_rooms/{roomCode}` guest update rule (`firestore.rules:533`) | Host-only fields check passes (`participantUids`, `participants`, `updatedAt`) |
| 2 | Rule evaluates `incoming().participants[0] == existing().participants[0]` (`firestore.rules:550`) | Rejects host-entry modification |
| 3 | Rule evaluates `isValidListenTogetherParticipants(request.resource.data)` (`firestore.rules:553`) | Rejects `role != 'guest'` or mismatched `uid` on slots `1..7` |
| 4 | Verified via `FIRESTORE_EMULATOR_HOST=127.0.0.1:8085 node --test firestore.test.js` (13/13 tests pass) | **Handled Safely** |

#### Conclusion
**Fix Verified** - Emulator tests confirm guests cannot tamper with host records or elevate participant roles, and non-HTTPS URLs are rejected server-side.

---

### 3. Plaintext Client Preferences, Library Storage & Unconfined Local File Paths
| Field | Value |
|---|---|
| Issue Type | Sensitive Data at Rest & Path Traversal in Local File Restore |
| Impact | High |
| Affected File | `LocalDataCipher.kt`, `AppUpdateManager.kt:1205`, `OfflineDownloadManager.kt:91`, `UserLibraryRepository.kt:260` |
| Test Scenario | Reading on-disk `SharedPreferences` / `library_v1.json` after writes, or injecting `"apk_path": "/data/data/com.sdmusic.app/files/outside.apk"` into `sd_music_app_update`. |

#### How It Was Fixed
Encrypted local session, playback order, service flag, update metadata, runtime config, and library JSON records with AES-256-GCM backed by Android Keystore (`LocalDataCipher`), and added canonical directory prefix checks (`resolveConfinedApkFile` inside `filesDir/updates/*.apk` and `getLocalAudioFile` inside `filesDir/`).

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | Data saved to `ListenTogetherSessionStore`, `PlaybackSessionStore`, `UserLibraryRepository`, `AppUpdateManager`, `MusicPreferencesRepository`, or `RuntimeConfigManager` calls `LocalDataCipher.encrypt(...)` | Stored bytes carry `ENC_V1:` AES-256-GCM envelope; plaintext secret strings do not appear on disk |
| 2 | Tampered APK path `/files/outside.apk` is loaded in `AppUpdateManager.restoreSavedUpdateIfValid()` | `resolveConfinedApkFile` checks `fileCanonical.startsWith(baseCanonical + File.separator)` inside `filesDir/updates` and returns `null` |
| 3 | Verified via `./gradlew :app:testDebugUnitTest --tests "com.sdmusic.app.SecurityHardeningTest"` (all assertions pass) | **Handled Safely** |

#### Conclusion
**Fix Verified** - Local client state is encrypted at rest via Android Keystore, tampered ciphertext fails GCM tag verification, and external path escapes are rejected.
