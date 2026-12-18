# LEPHONO: architecture and feature reference

**Status: a document, not a build.** Nothing here has been compiled, and no app code exists. This is the shape of the app and the list of things it could do, so you can cross out what you do not want before we start.

**How to read it.** Every feature has an ID (`C4`, `P7`, `K2`…) and a status:

| Mark | Meaning |
| --- | --- |
| **v1** | Build it in the first working version |
| **later** | Real, but after v1 runs on your phone |
| **no** | Android does not allow it, or it is not worth what it costs |
| **device check** | I believe it works, but it must be tested on your phone before we design around it |

You can answer with IDs ("C4 yes, C12 no, L5 later"). Nothing in this document reopens itself; if a decision is made here, later work assumes it.

---

## 1. What Lephono is, and what it is not

Lephono is one person's phone app: it dials, it shows who called, it holds the lines, the contacts and their groups, and it keeps the codes you actually need in one place.

It is fast before it is anything else: the dialpad is usable before the first frame settles, search never waits on a database, and the incoming-call screen shows a name in under a quarter of a second.

### 1.1 Not this

| Not this | Why |
| --- | --- |
| No messaging or SMS inbox | You said calls only. One exception is possible and marked **later** (C13, a canned reply to a missed call) |
| No social, feed, status, stories | Nothing to scroll |
| No cloud sync, no account, no login in v1 | The phone is the computer. Everything local. Backup is a file you move yourself (M18) |
| No call recording | Blocked on Android 10 and later for third-party apps. Android gives the call audio only to the system phone app; `VOICE_CALL` as an audio source needs a signature permission, and playback capture cannot capture voice calls. **no** |
| No VoIP, no second number service | That is a different product with a server |
| No notes app, no file manager, no habit tracker | Blife exists. Lephono stays a phone |
| No ads, no analytics, **no INTERNET permission in v1** | This is a decision, not an accident: with no network permission, "your data never leaves the phone" is a fact you can verify, not a promise |
| No tablet, no desktop, no web | One phone, one hand |

---

## 2. The platform constraints, first

These decide the whole design, so they come before the architecture. Where I am certain, I say so; where only your phone can answer, it is marked **device check**.

### 2.1 The default-dialer role

Android lets exactly one app be the phone app. It is a **role**, not a setting: `RoleManager.ROLE_DIALER`, requested with `RoleManager.createRequestRoleIntent()` (API 29+). Before Android 10, the same thing is done with `TelecomManager.ACTION_CHANGE_DEFAULT_DIALER`.

To hold it, an app must handle `Intent.ACTION_DIAL` and fully implement `InCallService`, both an incoming-call UI and an in-call UI. If the app returns a null binding when Telecom binds it, the system falls back to the preloaded dialer, tells the user, and takes the role away. Emergency calls **always** go to the preloaded dialer, even when Lephono holds the role. These three facts are from the Android documentation, not from memory.

What the role changes:

| Capability | With the role | Without the role |
| --- | --- | --- |
| Draw the in-call screen | Yes. Telecom binds your `InCallService` and your UI replaces the stock one | No. The stock dialer draws every call |
| Incoming-call UI on the lock screen | Yes, your Activity with `setShowWhenLocked` / `setTurnScreenOn` | No |
| Ring the phone | Yes, if you declare `TelecomManager.METADATA_IN_CALL_SERVICE_RINGING`, the app plays the ringtone itself | The system plays it |
| Missed-call notification | Yours, with your actions | The stock dialer's |
| Screen or block a call before it rings | Yes, via `CallScreeningService` (API 24+; on 29+ the binding follows the role and the separate `ROLE_CALL_SCREENING`) | No |
| Silence or reject a ringing call in code | Yes (`TelecomManager.endCall`, `ANSWER_PHONE_CALLS`) | **device check**: the permission alone is usually not enough |
| Write to the system call log | The framework writes it for you | Do not write it yourself (`WRITE_CALL_LOG` exists, but you would create duplicates) |
| Place a call on a chosen SIM | `TelecomManager.placeCall()` + `EXTRA_PHONE_ACCOUNT_HANDLE`, with the account list from `getCallCapablePhoneAccounts()` | `Intent.ACTION_CALL` + `EXTRA_PHONE_ACCOUNT_HANDLE`, if you can obtain a handle. **device check**: this is the first thing to test |
| Know which SIM a call came in on | `Call.Details` carries the account | Call log columns only |

Two consequences worth stating plainly:

1. **The role can be taken away at any moment**: by the user, by an OEM update, or by the system if the app stops satisfying the requirements. Lephono must check `RoleManager.isRoleHeld(ROLE_DIALER)` every time it comes to the foreground and degrade visibly, never crash.
2. **On some OEM builds the role cannot be given to a third-party app at all.** This is the single biggest risk in the project (§10.1). Phase 0 exists to answer it.

### 2.2 Permissions

| Permission | API | What it buys | What breaks without it |
| --- | --- | --- | --- |
| `READ_CONTACTS` | 1 | Read contacts, phones, groups, photos; reverse-lookup a number | Only Lephono's own contacts and the dialpad; no names on calls |
| `READ_PHONE_STATE` | 1 | Enumerate SIMs (`SubscriptionManager`), phone state, carrier name | No line list; single-line fallback; no per-line anything |
| `READ_CALL_LOG` | 16 (runtime since 23, own group since 28) | Read the call log, and, since Android 9, the phone number in phone-state broadcasts and `PhoneStateListener` | No history, no missed-call mirror, no number on incoming calls through that route |
| `CALL_PHONE` | 1 | `ACTION_CALL`, `placeCall`, USSD via `sendUssdRequest` | Dialling hands off to the stock dialer's confirm screen |
| `ANSWER_PHONE_CALLS` | 26 | Answer / end / reject from code | Buttons in the in-call screen do nothing |
| `READ_PHONE_NUMBERS` | 26 | The number on each SIM (`SubscriptionInfo.getNumber()`) | Lines show carrier and slot, but "my number" is empty, common in Egypt |
| `WRITE_CONTACTS` | 1 | Write the system ringtone or favourites, merge duplicates in the provider | All per-contact customisation stays inside Lephono (§4.1) |
| `POST_NOTIFICATIONS` | 33 | Missed-call notification, ongoing-call notification | No notification; the in-call screen still works |
| `USE_BIOMETRIC` | 28 | Unlock the codes vault | Vault falls back to the device PIN |
| `VIBRATE` | 1 | Per-contact vibration patterns | Ring only |
| `MODIFY_AUDIO_SETTINGS` | 1 | Speaker/route in the in-call screen | Route button disabled |
| `RECEIVE_BOOT_COMPLETED` | 1 | Re-arm the call-back queue after a reboot (M2) | Queue survives in the database but its alarms do not |
| `INTERNET` | none | **not requested in v1** | Nothing; that is the point |

Play Store policy restricts `READ_CALL_LOG` and `WRITE_CALL_LOG` to default-dialer apps. You are sideloading, so policy does not bind you, but it does mean the app could never go on Play as it is.

### 2.3 Call-log access rules, Android 9 and later

- Android 9 (API 28) created the `CALL_LOG` permission group and moved `READ_CALL_LOG`, `WRITE_CALL_LOG` and `PROCESS_OUTGOING_CALLS` into it. Without the permission, reading the provider throws `SecurityException`.
- Android 9 also stopped handing out phone numbers for free: the number in `PHONE_STATE_CHANGED` and in `PhoneStateListener` is empty without `READ_CALL_LOG`. Reading numbers from the broadcast needs both `READ_PHONE_STATE` and `READ_CALL_LOG`; reading them from `onCallStateChanged` needs only `READ_CALL_LOG`.
- `Calls.CACHED_NAME` and `CACHED_NUMBER_TYPE` are populated by the provider from the contacts database; on some builds they are blank without `READ_CONTACTS`. **device check**. Do not depend on them; Lephono resolves names itself from its own index.
- Per-line history comes from `Calls.PHONE_ACCOUNT_ID` and `Calls.PHONE_ACCOUNT_COMPONENT_NAME`. Whether those are filled for a third-party reader on your OEM build is a **device check**. Lephono also records its own line per call (§4.2, `call_index`), so per-line history works even if the system columns are empty for us.
- Android 10 and later changed how Telecom records and exposes calls. Whether a **non-default** dialer still sees the complete log, including the `PHONE_ACCOUNT_*` columns, on your phone is a **device check** and the second thing Phase 0 measures.

### 2.4 Lines and SIMs: how they are enumerated

| Fact | API | Status |
| --- | --- | --- |
| Active SIMs | `SubscriptionManager.getActiveSubscriptionInfoList()`, requires `READ_PHONE_STATE` (documented); since API 35 it never returns null | Verified |
| Each SIM's identity | `SubscriptionInfo.getSubscriptionId()`, `getSimSlotIndex()`, `getCarrierName()`, `getDisplayName()`, `getNumber()`, `getIconTint()`, `getMcc()`, `getMnc()`, `isEmbedded()` | Verified; `getNumber()` needs `READ_PHONE_NUMBERS` and often returns empty |
| Slot count | `TelephonyManager.getActiveModemCount()` (API 30+) / `getPhoneCount()` | Verified |
| SIM state per slot | `TelephonyManager.getSimState(slot)` | Verified |
| System default voice line | `SubscriptionManager.getDefaultVoiceSubscriptionId()` | Verified API, value depends on the user's setting |
| Call-capable accounts (what Telecom will actually route through) | `TelecomManager.getCallCapablePhoneAccounts()` | **device check** for a non-default dialer |
| eSIM provisioning (download a profile) | `EuiccManager.downloadSubscription()` | **no**, needs carrier privileges or a privileged permission. Lephono can show eSIM lines that exist; it cannot add one |
| Turn a SIM off | `TelephonyManager.setSimPowerState()` | **no**, system permission |

### 2.5 Contacts: the provider versus an owned store

The system owns contacts. Every other app on the phone writes to the same `ContactsContract` provider, and the account sync adapters (Google, WhatsApp, Truecaller) write there too. Lephono **does not** own a contacts database as its source of truth. It keeps a mirror it can rebuild at any time, plus its own overlay tables for the things the provider has no column for.

The reason is not purity. If Lephono owned contacts, the first time you add a contact in the stock contacts app, or the first time WhatsApp syncs, you would have two lists, and the one in Lephono would be wrong.

### 2.6 Verified versus device check, collected

| Claim | Status |
| --- | --- |
| `RoleManager.ROLE_DIALER` requirements (handle `ACTION_DIAL`, full `InCallService`), null binding loses the role, emergency always goes to the preloaded dialer | Verified in Android docs |
| `METADATA_IN_CALL_SERVICE_UI` / `METADATA_IN_CALL_SERVICE_RINGING` | Verified in Android docs |
| Android 9 call-log permission group and the phone-number restriction | Verified in Android docs |
| `SubscriptionManager.getActiveSubscriptionInfoList()` requires `READ_PHONE_STATE` | Verified in Android docs |
| `TelecomManager.placeCall()` + `EXTRA_PHONE_ACCOUNT_HANDLE` | Verified as the documented path for the default dialer |
| Third-party app can hold the dialer role on **your** phone | **device check** (Phase 0) |
| A non-default app can list call-capable accounts and pick one per call | **device check** |
| `ANSWER_PHONE_CALLS` lets a non-default app end a ringing call | **device check** |
| The full call log (with `PHONE_ACCOUNT_*`) is readable by a non-default app | **device check** |
| `sendUssdRequest` returns the carrier's reply on Egyptian networks / VoLTE | **device check** (varies by carrier) |
| Writing the system blocklist works for us (`BlockedNumberContract`) | **device check**: needs the role on most builds; fallback is our own list + `CallScreeningService` |

---

## 3. Architecture

### 3.1 Modules

```
lephono/
  settings.gradle.kts
  gradle/libs.versions.toml          every version number, one place
  build-logic/                       two convention plugins, not five
  core-model/                        pure Kotlin, no android.*
  core-data/                         Room, DAOs, repositories, mirror sync, search
  core-ui/                           theme, components, dialpad, contact row, RTL kit
  platform-telecom/                  role, TelecomManager, InCallService, screening, SIMs
  app/                               activities, navigation, view models, manifest
```

| Module | Owns | Android APIs it may touch | Must never |
| --- | --- | --- | --- |
| `core-model` | `PhoneNumber`, `T9Key`, `CallDirection`, `ContactStyle`, `CodeKind`, `LineSpec`, and the pure rules (normalisation, matching, sorting keys) | none | import `android.*` at all. Its tests are plain JUnit and run in CI in seconds |
| `core-data` | The mirror, the overlay tables, `call_index`, the vault rows, the search index | `ContactsContract`, `CallLog`, `Room`, `ContentResolver`, `DataStore` | be called from a composable or from `onCreate` of the service |
| `core-ui` | The look: colours, type, the dialpad, the row, the avatar, empty states, the RTL kit | Compose, Coil | know about Telecom or the provider |
| `platform-telecom` | Role state, accounts, placing calls, the bound `InCallService`, screening, SIM enumeration | `RoleManager`, `TelecomManager`, `InCallService`, `CallScreeningService`, `SubscriptionManager`, `TelephonyManager` | write to the database on the main thread; be optional, the app must run without the role |
| `app` | Activities, navigation, view models, the object graph, the manifest | Compose, `BiometricPrompt` | hold business rules that belong in `core-model` |

The stack is Blife's, because it already works on your phone and in your hands: Kotlin, Jetpack Compose, Material 3, Room, KSP, one dark-first theme file, every string in `strings.xml` with an Arabic twin, no gradients. What Android forces to be different is listed in §3.6; what it forces to be *added* is a bound service, a second process surface (the lock-screen Activity) and four dangerous permissions. No Rust, no NDK, no native code: nothing in a dialer needs it, and the one place it might (audio) is the one place Android does not let us go.

Blife had four layers inside one module. Lephono gets modules because the in-call service and the dialer UI have different lifetimes and different failure modes, and because `platform-telecom` is the piece that must stay tiny.

**DI: manual, in `app/`.** One `AppGraph` object built lazily on first use, holding the database, the repositories and the index. Hilt would work, but on a five-module single-app project it buys nothing and costs cold start, which is the one number this app is judged on. If you want Hilt later, it drops in without touching `core-model`.

### 3.2 The layers, and what owns the dialer UI

```
Compose (app/, core-ui/)
        ↑ state
ViewModels (app/)
        ↑ suspend / Flow
Repositories (core-data/)
        ↑                    ↑
Room mirror + overlay     platform-telecom
        ↑                    ↑
ContentObserver        Telecom / TelecomManager / RoleManager
        ↑
ContactsContract, CallLog
```

| Question | Owner | APIs |
| --- | --- | --- |
| What is on the dialpad right now | `app/` (in-memory `DialpadState`) | Compose state only. No data source on the typing path |
| What does this digit string match | `core-data` (`SearchRepository`) | Room, one indexed query |
| What is this number's name | `core-data` (mirror + LRU) | Room; refreshed by the sync worker |
| Can we draw an in-call screen | `platform-telecom` (`RoleState`) | `RoleManager` |
| Place this call on this line | `platform-telecom` (`CallPlacer`) | `TelecomManager.placeCall` or `Intent.ACTION_CALL` |
| Draw the in-call screen | `app/` (`InCallActivity`), fed by `platform-telecom` (`LephonoInCallService`) | `InCallService`, `Call`, `Call.Callback`, `CallAudioState` |
| Ring the phone | `platform-telecom` | the ringing metadata + `Ringtone`/`MediaPlayer` |
| Read the call log | `core-data` (`CallLogMirror`) | `CallLog.Calls`, `ContentObserver` |
| Hold the codes | `core-data` (`VaultRepository`) | Room + `EncryptedFile`-style AES-GCM with a Keystore key |

### 3.3 The surfaces Android expects

| Component | Declaration | Why |
| --- | --- | --- |
| `MainActivity` | `launcher`, `singleTask`, exported | The app |
| `DialtactsActivity` (alias or same activity with an intent filter) | `ACTION_DIAL` with `tel:` scheme, `ACTION_VIEW` for `tel:` | **Required** to be eligible for the role |
| `LephonoInCallService` | `service` with `BIND_INCALL_SERVICE`, `telecom` permission, `METADATA_IN_CALL_SERVICE_UI` and `METADATA_IN_CALL_SERVICE_RINGING` | **Required**. Also the reason per-contact ringtones can be fully ours |
| `InCallActivity` | not exported, `showWhenLocked`, `turnScreenOn`, `launchMode=singleTask`, `excludeFromRecents` | Drawn by the service on call events |
| `LephonoScreeningService` | `service` with `BIND_SCREENING_SERVICE` | Silencing and blocking before the ring |
| `BootReceiver` | `RECEIVE_BOOT_COMPLETED` | Re-arms the call-back queue (M2) |
| `CallLogObserver` | registered in `core-data` | Keeps the mirror warm |

### 3.4 The three hot paths

**Opening the app.** `MainActivity` → Compose → `DialpadScreen`. The dialpad is static layout plus an in-memory digit string; it renders with no data. In parallel, `AppGraph` is created, the role check runs on `Dispatchers.IO`, and Room opens on the first query. Nothing on this path awaits the contacts provider.

**Typing.** Each digit appends to `DialpadState.query`. The first digit fires one indexed Room query on `Dispatchers.Default`; results replace a `List<SearchHit>` that only the results area reads. The digit field and the results area are separate state reads, so a keystroke does not recompose the keypad.

**Placing a call.** `CallPlacer.place(number, line)`:
1. Role held → `TelecomManager.placeCall(tel:number, bundle{EXTRA_PHONE_ACCOUNT_HANDLE})`.
2. No role, handle available → `Intent.ACTION_CALL` with the same extra.
3. No role, no handle → `Intent.ACTION_DIAL` (the stock dialer finishes the job).

**A call arriving.** Telecom binds `LephonoInCallService` → `onCallAdded(call)` → resolve the name from the in-memory LRU (200 most-called numbers, primed at app start) → if it misses, one indexed Room lookup on `Dispatchers.IO` → start `InCallActivity` with `FLAG_ACTIVITY_NEW_TASK`, `setShowWhenLocked(true)`, `setTurnScreenOn(true)`. Register a `Call.Callback` for state, `CallAudioState`, mute and DTMF. On `DISCONNECTED`, write one `call_index` row.

**A call ending.** The system writes the call log; our observer picks it up and reconciles `call_index` by `system_call_id`. If the system row is missing (some OEMs, some call types), our row stays and is marked `system_call_id = null`.

### 3.5 Boundaries that keep it fast

1. No `ContentResolver` query on the main thread. Not for one contact, not for one row.
2. The UI reads Room and nothing else. The provider is touched by the sync worker and by `CallLogMirror`, never by a composable.
3. The dialpad's first frame waits for no data. Ever.
4. Search is an indexed equality lookup on a precomputed key. No `LIKE '%x%'`, no `COLLATE NOCASE` scan, no regex.
5. `InCallService.onCreate` does nothing but store the app graph reference. No Room, no disk, no network.
6. The in-call path never depends on WorkManager. WorkManager can be deferred by Doze; a ringing phone cannot.
7. Contact photos are decoded at row size, through one Coil image loader with a bounded disk cache.
8. One `ContentObserver`, one sync worker, one dirty flag. Not one observer per screen.

### 3.6 Where Android forces a different shape than Blife

| Blife | Lephono | Why |
| --- | --- | --- |
| Room is the source of truth | The system is the source of truth for contacts and call log; Room is a rebuildable mirror plus an overlay | Other apps write the provider; a copy would drift |
| One Activity, one process | A bound `InCallService`, a lock-screen Activity, an exported dialer Activity | Telecom owns the call lifecycle, not us |
| No runtime permissions beyond notifications | Four dangerous permissions and a role, and a UI that must stay usable with any of them refused | §7 |
| WorkManager for reminders | WorkManager for sync only; the call path is synchronous | Doze |
| Strings and dates | Numbers, digits, collation, and a dialpad that must not mirror in RTL | §8 |
| Logic in pure Kotlin, tested in CI | Same, plus `core-model` holds the number and T9 rules so they are testable without a device | No emulator anywhere in your setup |

---

## 4. Data model

### 4.1 Who owns what

| Data | Owner | How Lephono uses it |
| --- | --- | --- |
| Contact names, phones, emails, companies | **System** (read-through) | Mirrored into `contact` / `phone`, rebuilt on demand |
| Contact photo | **System**, with an optional Lephono override | Override wins inside Lephono only |
| Groups (system) | **System** (read-only) | Shown as read-only, importable once |
| Groups (Lephono's) | **Lephono** | Created, coloured, pinned, used for line and ring rules |
| Ringtone | **Lephono**, if it declares the ringing metadata; otherwise the system contact | A copy of the audio lives in app storage, so no permission is needed to play it |
| Call log | **System** | Mirrored into `call_index` for filters, search and per-line history |
| Lines / SIMs | **System** | Labels, colours and per-line defaults are Lephono's |
| Per-contact colour, avatar, badge, layout, rules, default line | **Lephono** | The whole overlay |
| Codes vault | **Lephono**, encrypted | Never leaves the app |
| Speed dial, favourites order, settings, deferred calls | **Lephono** | none |

The rule behind the table: **if another app must see it, the system owns it; if only Lephono must see it, Lephono owns it.** Per-contact colour is ours because no other app has a column for it. The ringtone is ours because we ring the phone ourselves.

### 4.2 Tables

```sql
-- Mirror. Deletable and rebuildable at any time. Nothing here is authoritative.
contact(id INTEGER PRIMARY KEY, lookup_key TEXT UNIQUE NOT NULL, contact_id INTEGER,
        display_name TEXT, name_normalised TEXT, sort_key BLOB, script INTEGER,
        starred INTEGER NOT NULL DEFAULT 0, photo_uri TEXT, photo_override TEXT,
        last_updated INTEGER)
phone(id INTEGER PRIMARY KEY, lookup_key TEXT NOT NULL, number_e164 TEXT, number_raw TEXT,
      number_tail TEXT, type INTEGER, label TEXT, is_primary INTEGER NOT NULL DEFAULT 0)
phone_key(phone_id INTEGER NOT NULL, key TEXT NOT NULL, kind INTEGER NOT NULL,
          PRIMARY KEY(phone_id, key, kind))          -- kind: 0 digits, 1 arabic T9, 2 latin T9

grp(id INTEGER PRIMARY KEY, system_group_id INTEGER, title TEXT, colour INTEGER,
    icon TEXT, pinned INTEGER NOT NULL DEFAULT 0, is_system INTEGER NOT NULL DEFAULT 0,
    ring_mode INTEGER, default_sub_id INTEGER)
group_member(group_id INTEGER NOT NULL, lookup_key TEXT NOT NULL,
             PRIMARY KEY(group_id, lookup_key))

contact_style(lookup_key TEXT PRIMARY KEY, colour INTEGER, avatar TEXT, badge TEXT,
              layout TEXT, ring_mode INTEGER, ringtone TEXT, vibration TEXT,
              default_sub_id INTEGER, quiet_from INTEGER, quiet_to INTEGER,
              quiet_action INTEGER, call_rule TEXT, updated_at INTEGER)

line(sub_id INTEGER PRIMARY KEY, slot INTEGER, label TEXT, colour INTEGER,
     carrier TEXT, sim_name TEXT, number_e164 TEXT, is_default_voice INTEGER,
     monthly_minutes INTEGER, seen_at INTEGER)

call_index(id INTEGER PRIMARY KEY, system_call_id INTEGER, number_e164 TEXT, number_tail TEXT,
           lookup_key TEXT, direction INTEGER, kind INTEGER, started_at INTEGER,
           duration INTEGER, sub_id INTEGER, account_id TEXT, is_new INTEGER,
           tag TEXT, note TEXT)
CREATE INDEX ix_call_started ON call_index(started_at DESC);
CREATE INDEX ix_call_tail ON call_index(number_tail);

code(id INTEGER PRIMARY KEY, label TEXT NOT NULL, kind INTEGER NOT NULL,
     payload_cipher BLOB NOT NULL, payload_iv BLOB NOT NULL,
     note_cipher BLOB, note_iv BLOB, tags TEXT, lookup_key TEXT,
     use_count INTEGER NOT NULL DEFAULT 0, last_used_at INTEGER,
     created_at INTEGER, sort INTEGER)
code_use(code_id INTEGER NOT NULL, used_at INTEGER NOT NULL)
CREATE INDEX ix_code_label ON code(label);

speed_dial(slot INTEGER PRIMARY KEY, target TEXT NOT NULL, kind INTEGER NOT NULL)
deferred_call(id INTEGER PRIMARY KEY, number_e164 TEXT, lookup_key TEXT, at INTEGER NOT NULL,
              note TEXT, sub_id INTEGER)
setting(key TEXT PRIMARY KEY, value TEXT NOT NULL)
```

Notes that matter more than the column names:

- **`lookup_key`, not `contact_id`.** `contact_id` changes when the provider rebuilds or when accounts are removed; the lookup key survives. Every Lephono-owned table joins on `lookup_key`.
- **`number_e164` plus `number_tail`.** Incoming calls sometimes arrive without a country code. Matching compares `number_e164` first, then the last 7 digits (`number_tail`). Egypt: mobile numbers are 10 national digits after `+20`, so a tail of 7 is safely unique enough for matching a call to a name, and a mismatch is shown as a raw number rather than a wrong name.
- **`phone_key` holds several keys per number.** One row for the digits, one for the Arabic T9 key, one for the Latin T9 key, one for the transliteration. This is why search is an equality lookup (§6).
- **`call_index` is a mirror with a tag column.** Your tags ("called back", "later", "work") live here and never in the system log, because the system log has no column for them and gets wiped by the OEM's "clear call history".
- **No plaintext secret anywhere.** `payload_cipher` and `payload_iv` only; the note is encrypted too. A `SELECT *` on the database shows a label, a kind and two blobs.

### 4.3 Reconciliation

| Problem | Rule |
| --- | --- |
| First run | Full read of `ContactsContract.Contacts` + `CommonDataKinds.Phone`, in pages of 500, inside a transaction, off the main thread. Show progress, not a spinner over an empty screen |
| Later runs | Delta: `Contacts.CONTACT_LAST_UPDATED_TIMESTAMP` greater than the last sync, plus `ContactsContract.DeletedContacts` for removals. Fall back to a full rebuild if the count differs by more than 5% |
| A rename or a new number | The delta catches it; the mirror is at most seconds old because a `ContentObserver` marks it dirty and a worker runs |
| Deleted contact, live call history | `call_index` keeps the number and a null `lookup_key`; the row shows the raw number. History never disappears because a contact did |
| Two contacts, same number | Both are shown in the contact list; the call row resolves to the one that was called last (a `call_index` fact, not a guess) |
| Duplicates | Detect by `number_e164` equality across `lookup_key`s. Suggest a merge; the merge is a display-level link in v1 (`P3`), a provider-level aggregation only later |
| Provider unavailable (permission refused, account removed) | Mirror stays, marked stale, with a banner. Nothing is deleted on a failed sync |
| Rebuild | `DELETE FROM contact; DELETE FROM phone;` and re-read. Everything in the overlay is keyed by `lookup_key`, so the overlay survives a rebuild, this is the test that proves the model |

---

## 5. The features

Five areas you asked for, then a section of ideas that are mine (§5.6). The hard part of each area is written first, then the table.

### 5.1 Calls and dialling

**The dialpad** is a fixed 3×4 grid, digits 1-9, `*`, `0`, `#`. Long-press `0` gives `+`. The digit field is a single line that shrinks its type as the number grows and never scrolls horizontally. The dial button is on the right, the backspace on the left, and both stay in the same place whatever the language. Haptics on every key, at a strength you choose.

**T9 search** is the part that makes or breaks the app, and it is entirely ours: we compute the keys, we never ask a keyboard for them (§8.2). Typing `5282` finds "Layla" through the Latin key, "لبنى" through the Arabic key, and any number containing `5282` through the digit key: three keys, one index, one query.

**Smart redial** replaces the "call" button when the field is empty: it calls the number you call most at this hour, not the last number. Long-press it for the last number, plain. This is one query over `call_index` grouped by hour, cached for the day.

**History** is a paged list over `call_index`, grouped by day, with a filter row (all / missed / incoming / outgoing / blocked / per line / per group). Long-press gives the actions; the row itself calls back on the line it last used.

**Missed calls** are the one thing that is genuinely different with the role. With it, Lephono posts the notification, keeps the badge, and can offer "call back", "remind me", "silence this number". Without it, the stock dialer posts the notification and Lephono's history is a mirror that is a few seconds behind.

**The in-call screen** is a single Activity with four zones: the contact (photo, name, colour), the state (timer, "ringing", "on hold"), the controls (mute, keypad, speaker, hold, add call, end), and the line badge. It is drawn by our `InCallService`, so it can be whatever we want it to be, which is exactly what the stock dialer will not do.

| ID | Feature | What it does | Status |
| --- | --- | --- | --- |
| C1 | Dialpad | 3×4, long-press `0` = `+`, haptics, size and shape configurable | v1 |
| C2 | Paste to dial | Paste a number from any app, the dialpad offers it (Android 12+ shows its own clipboard notice) | v1 |
| C3 | T9 across names and numbers | Arabic names, Latin names, digits, one query | v1 |
| C4 | Search by the last four digits | `7741` finds `010 1234 7741`. How people actually remember numbers | v1 |
| C5 | Smart redial | The call button calls your most-called number at this hour; long-press for the last number | v1 |
| C6 | History with filters | All / missed / incoming / outgoing / blocked, plus per line and per group | v1 |
| C7 | Missed-call handling | Notification, badge, mark all read, "call back" and "remind me" actions | v1 (own notification only with the role) |
| C8 | Speed dial 2-9 | Long-press a dialpad digit; the slot shows as a small hint on the key | v1 |
| C9 | Silence an unknown caller | Reject to voicemail or silence the ringer, from the incoming screen | v1 with the role; **device check** without it |
| C10 | Block a number | System blocklist when we hold the role, our own list otherwise, both enforced by `CallScreeningService` | v1 |
| C11 | In-call screen | Name, photo, timer, mute, keypad, speaker, hold, add call, end, line badge | v1 |
| C12 | DTMF sequences | A number can carry `,` (pause) and `;` (wait) so a calling-card or IVR string dials itself | v1 |
| C13 | Reject with a one-line reply | Sends a canned SMS to a missed call ("in a meeting") | later, needs `SEND_SMS` and it is the one place messaging enters |
| C14 | Call back later | A missed call can be queued with a time; it survives a reboot and reminds you | v1 |
| C15 | Day headers | "Today", "Yesterday", weekday names, dates | v1 |
| C16 | Search history | By name, number, code, or note | v1 |
| C17 | Note on a number | A free line attached to a number, not a contact ("gate code 4411") | v1 |
| C18 | Conference and call waiting UI | Shows held calls and merges them | v1 display; merging is Telecom's call |
| C19 | Video calling | none | **no** (needs a VoIP stack) |
| C20 | Call recording | none | **no** (blocked on Android 10+ for third-party apps) |
| C21 | Spam identification | Offline only: numbers you never call back, numbers that called 3+ times in a day | later |
| C22 | Caller ID for numbers not in contacts | Shows last contact, line and any linked code | v1 (M6) |
| C23 | Arabic on-screen keypad | A dialpad that also shows Arabic letters for T9 | later |
| C24 | Quick Settings tile | A tile that opens the dialpad from anywhere | later |
| C25 | Widgets | 4×1 dialpad, 2×2 favourites | later |
| C26 | Android Auto | none | later, and only with the role and the Car App Library; the stock dialer is what Auto uses today |

### 5.2 Lines and SIMs

The hard part is not the UI, it is that a non-default dialer may not be allowed to choose the SIM. So the design has three tiers and it degrades in order: place on a chosen account → place with an account extra through `ACTION_CALL` → hand the whole thing to the stock dialer with `ACTION_DIAL` (which will ask).

Line identity is `subId` from `SubscriptionManager`, and it is stable enough to key `line` on. The system call log identifies a line by `PHONE_ACCOUNT_ID` + component name, which is a different key; `call_index` stores both and maps them when it can.

The single-SIM rule: **one SIM means no picker, anywhere.** No "choose a line" dialog, no line badge in the call button, no line column in history. The picker appears the day a second SIM appears, and not before.

| ID | Feature | What it does | Status |
| --- | --- | --- | --- |
| L1 | Line list | Every active SIM with carrier, slot, colour and an editable label | v1 |
| L2 | Per-call line picker | Long-press the call button, or a small chevron, to choose the line | v1 (**device check** for the non-default path) |
| L3 | Default line per contact | One contact always goes out on one line, unless you override it that time | v1 |
| L4 | Default line per group | "Family" on the personal SIM, "work" on the other | v1 |
| L5 | Per-line history | Filter the log by line; a per-line view with totals | v1 |
| L6 | Minutes ledger | Minutes and call count per line, this month, from `call_index` | v1 |
| L7 | Ask every time | A mode where every call shows the picker | v1 |
| L8 | Line labels | "Vodafone", "WE", "work", with a colour that follows the line everywhere | v1 |
| L9 | eSIM management | Adding or switching an eSIM profile | **no** (privileged) |
| L10 | Turning a SIM off | none | **no** (system permission); we can open the system SIM settings |
| L11 | Plan budget | You enter the minutes in your bundle; the app warns at 80% | v1 (M8) |
| L12 | SIM health | Signal, SIM state, roaming flag, read-only | v1 |
| L13 | Cost per minute per line | A rate you enter, so history can show an estimate | later |

### 5.3 Contacts, groups, and the per-contact customisation

The list is a `LazyColumn` over the mirror with a sticky alphabet index on the right (Arabic letters when the app is in Arabic, Latin when it is not, §8.3), a favourites row on top, and a search field that is the same search as the dialpad. Rows are 56 dp tall, 64 with photos, and the whole list scrolls at 60 fps over ten thousand contacts because it reads Room with `Paging 3` and never the provider.

**Groups** are Lephono's. The phone's own groups are read-only (they belong to Google or the OEM's sync), so Lephono keeps its own table and shows the system ones as a separate, non-editable section. A group carries a colour, an icon, an optional default line, an optional ring mode, and it appears as a filter in the dialer search.

**Per-contact customisation** is the part you asked for, and it is the part where Android's limits matter. Inside Lephono it can reach everything: colour, avatar, ringtone, vibration, layout, badge, default line, ring mode, quiet hours, and a call behaviour. Outside Lephono it reaches nothing, because no other app has a column for "this person is purple". That is fine, the customisation is for you, not for the system.

The exception is the ringtone, and only because of the ringing metadata: when Lephono plays the ringtone itself, the per-contact ringtone is a Lephono row pointing at a file in app storage. If we ever stop ringing, the ringtone has to move into the system contact (`Contacts.CUSTOM_RINGTONE`, needs `WRITE_CONTACTS`, and the URI must be readable by the phone process).

| ID | Feature | What it does | Status |
| --- | --- | --- | --- |
| P1 | Contact list with fast scroll | Sticky alphabet index, photos, group colour dot, 60 fps | v1 |
| P2 | Groups | Create, colour, icon, pin, default line, ring mode; a filter in search | v1 |
| P3 | Duplicate detection and merge | Finds contacts sharing a number; merges are a display link first | v1 (detect + display merge); provider-level aggregation **later** |
| P4 | Favourites | Starred contacts in a top row and as a home-screen section | v1 |
| P5 | Per-contact colour | Tints the row, the avatar ring, the call screen and the notification | v1 |
| P6 | Per-contact photo | Uses the system photo, or an override that only Lephono shows | v1 |
| P7 | Per-contact ringtone | A file you pick; Lephono rings with it | v1 (own ringing); system contact **device check** |
| P8 | Per-contact vibration | Pattern per contact, so you know who it is without looking | v1 |
| P9 | Per-contact line | One person, one SIM, always | v1 |
| P10 | Per-contact ring mode | Ring, vibrate, silent, for this person only | v1 |
| P11 | Quiet hours per contact | Between 23:00 and 07:00 this person rings silently, unless they call twice | v1 (M3) |
| P12 | Per-contact call behaviour | Auto-speaker, auto-answer (later), always record (no), announce the name aloud | v1 for auto-speaker and announce; auto-answer **later** |
| P13 | Contact card | Photo, groups, last calls, notes, linked codes, line, minutes this month | v1 |
| P14 | Long-press actions | Call on the other line, copy the number, add to a group, attach a code, add a note | v1 |
| P15 | Sort modes | By name (locale collation), by last talked, by most called, by group | v1 |
| P16 | Search by company, note or code | The same search box, other columns | v1 |
| P17 | vCard export | One file, or one per group | v1 |
| P18 | vCard import | none | later |
| P19 | Write our colour into the system contact | none | **no**. There is no column for it, and faking it with a label would be a lie |
| P20 | Contact birthdays | none | **no** (that is Blife's kind of feature, not the phone's) |

### 5.4 The codes vault: الأكواد المهمة

A small section inside the calls area, exactly as you described: a row at the top of the history screen and a swipe-up sheet from the dialpad, both opening the same screen. It is not a second app.

**What it holds.** USSD strings (`*100#`, `*9*1#`), service PINs, door and gate codes, extensions, IVR sequences, recharge patterns, and the odd number you can never remember. Each code has a label, a kind, optional tags, an optional note, an optional contact it belongs to, and a use counter.

**Why it is not in the call log.** Dialling `*100#` through `ACTION_CALL` creates a call-log entry, so your history fills with codes and the real calls get lost. Lephono runs USSD through `TelephonyManager.sendUssdRequest()` instead (API 26+), which starts a USSD session and does not write a call row. Codes never touch the history, and the history never shows a code.

Two honest exceptions:
- Some codes are intercepted by the system phone app (`*#06#` for the IMEI, the service-menu codes). A third-party app cannot run those; Lephono stores them as copyable text and says so on the row.
- `sendUssdRequest` needs the network's cooperation; on some VoLTE configurations and some carriers the reply never arrives. **device check**. If it fails, the row falls back to "dial this" through the dialer.

**Storage.** The same model as Blife's vault, because it worked: AES-GCM, a key generated in the Android Keystore and never exportable, a random IV per row, ciphertext only in the database, `FLAG_SECURE` on the screen so it cannot be screenshotted, the clipboard marked sensitive on Android 13+ and cleared after 30 seconds, and auto-lock after three idle minutes.

| ID | Feature | What it does | Status |
| --- | --- | --- | --- |
| K1 | Save a code | Label, kind (USSD / PIN / door / sequence / plain), tags, note, contact | v1 |
| K2 | One-tap run | USSD codes run through `sendUssdRequest`; DTMF sequences play during a call | v1 |
| K3 | Copy with a timer | Copies, marks the clip sensitive, clears it after 30 seconds | v1 |
| K4 | Search | By label, tag, number or contact, including the digits of the code itself | v1 |
| K5 | Never in the call log | No `ACTION_CALL` for a code, ever | v1 |
| K6 | Locked | Biometric or device PIN, auto-lock, `FLAG_SECURE` | v1 |
| K7 | Use counter | How many times, and when last | v1 |
| K8 | Link to a contact | The extension, the door code, the account number | v1 |
| K9 | Tags and groups | "Bank", "Home", "SIM" | v1 |
| K10 | Save from the call log | A USSD string you dialled by hand is offered for saving | v1 (M4) |
| K11 | Recharge patterns | `*123*<amount>#` with a field to fill: "20" → the whole string | v1 (M14) |
| K12 | Last USSD reply | The carrier's reply is shown and kept for the last few runs (balance checks) | v1, **device check** on your carrier |
| K13 | Paste a list | Import `label: code` lines from a text file | later |
| K14 | Encrypted export | A file you keep yourself; restore needs the same key or a passphrase | v1 (M18) |
| K15 | Share a code | none | **no**. The whole point is that it does not leave |
| K16 | Auto-fill a PIN into an IVR call | Plays the stored DTMF sequence once the call connects | later |
| K17 | Print | none | **no** |

### 5.5 Customisation

Three levels, and they are deliberately separate:

1. **The app's look**: theme, dialpad shape, density, fonts, digit style. One screen, applied everywhere.
2. **The line's look**: each SIM has a colour that follows it through history, the picker and the call screen.
3. **The person's look**: each contact can override the row, the avatar, the call screen background, the ringtone and the vibration.

The ceiling is honest: customisation reaches the screens Lephono draws. It does not reach the notification Android draws for a missed call when we are not the dialer, the status bar, other apps' caller ID, or the lock screen's own presentation on OEM builds that redraw it. Those are the system's pixels.

| ID | Feature | What it does | Status |
| --- | --- | --- | --- |
| U1 | Dark-first themes | Near-black, one accent, no gradients (the Blife rule, kept) | v1 |
| U2 | Theme by time of day | A theme per period you define, switched automatically | v1 |
| U3 | Dialpad look | Circle / rounded / square keys, key size, gap, digit font, letters on or off | v1 |
| U4 | Density | Compact, comfortable, large: row height and avatar size | v1 |
| U5 | Per-contact colour | Row, avatar ring, call screen, notification accent | v1 |
| U6 | Per-contact layout | Big avatar, or one compact line | v1 |
| U7 | Per-contact call screen | A background image or a colour, with the name over it | v1 |
| U8 | Group colour | Follows the group everywhere, and into the dialer search results | v1 |
| U9 | Fonts and sizes | App-wide scale; a bundled Arabic face or the system one | v1 |
| U10 | One-handed mode | The dialpad sits in the bottom third, history above | v1 (M19) |
| U11 | Call screen gestures | Swipe up to answer, down to reject, configurable | v1 |
| U12 | App icon variants | A different launcher icon per mood, via an `activity-alias` swap | later (works without any role) |
| U13 | Accent per group | The favourites row takes the group's colour | v1 |
| U14 | Ringtones per group | One sound for family, one for work | v1 |
| U15 | What customisation cannot reach | The system's notification, the status bar, other apps, the OEM lock screen | **no**, by design (§10) |

### 5.6 Ideas that are mine, not yours

You said "ولو عندك أفكار حطها". These are all droppable, and none of them are from your brief. The first five came out of the planning conversation around this document; the rest are mine.

| ID | Idea | What it does, and why it earns its place | Status |
| --- | --- | --- | --- |
| M1 | A dialpad that knows the hour | The recent strip and the call button reorder by what you actually call at this time of day. Pure counting over `call_index`, no model, no cloud. At 2 a.m. it offers the three people you call at 2 a.m. | v1 |
| M2 | A call-back queue that survives a reboot | "Remind me to call him back at 9" is a row plus an alarm, re-armed by a boot receiver. It is the one thing a missed call really needs, and the stock dialer's version is a snooze that dies | v1 |
| M3 | Night rules per contact, not per phone | Android's Do Not Disturb is one switch for the whole phone. Lephono can ring for the four people who matter at 3 a.m. and silence everyone else, because it owns the ringing. This is the feature I would build first after the dialpad | v1 |
| M4 | A vault that reads the call log | Dial `*100#` by hand once and the app offers to save it with a label. Codes get in without a form | v1 |
| M5 | Search by the last four digits | Nobody remembers a full number. `7741` finds it | v1 |
| M6 | "Who is this?" for a number you do not have | The last time you called it, from which line, how long you talked, and any code attached. No network, no caller-ID database, just your own history | v1 |
| M7 | Silence at night, by default | Between the hours you set, unknown numbers go to voicemail without ringing; starred contacts and chosen groups ring normally. Egypt gets spam calls at 2 a.m.; this is the answer, and it needs the role plus screening | v1 |
| M8 | A minutes budget with a warning | You enter what your bundle gives you; the ledger warns at 80% and shows what is left per line | v1 |
| M9 | End-of-day triage | One screen at night: what you missed, who you owe a call, what you said you would call back. Built from `call_index` and the queue | v1 |
| M10 | Share a number into Lephono | Share a number from any app, or from a Quick Settings tile, and it lands on the dialpad. The stock dialer is a destination, not a tool | v1 |
| M11 | Long-press anything | A history row, a contact, a code: long-press gives the four actions that apply to that kind of thing, in place | v1 |
| M12 | Recharge patterns | A code with a hole in it: `*123*{amount}#`, fill 20, dial. Saves the mental arithmetic and the typos | v1 |
| M13 | A quiet log | Calls you silenced or blocked go to their own list, not into the main history. You keep the record without the noise | v1 |
| M14 | IVR helper | During a call, the keypad shows your saved sequence for that number ("1, then 0, then your ID"), so you are not guessing at a menu | later |
| M15 | The four people I actually call | A 2×2 widget and a home-screen block, chosen by frequency, not by favourites | later |
| M16 | Minutes per person | What a relationship costs in minutes this month. Useless to some people; interesting to anyone with two SIMs and a budget | later |
| M17 | A dialpad that is also a search box for everything | Typing `7741` also matches a code, a note and a contact's extension, in one list | v1 |
| M18 | Backup you can hold | One encrypted file, exported by hand, restorable with the same key or a passphrase. No cloud, no account, no INTERNET permission | v1 |
| M19 | One-handed at night | A layout where the dialpad and the call button are in the bottom third and the history scrolls above them | v1 |
| M20 | The codes sheet | Swipe up from the dialpad for codes, instead of a screen you have to navigate to. The vault is one gesture from the number you are about to dial | v1 |
| M21 | Call log as a calendar | The month view of who you talked to, on which day | later |
| M22 | Two-SIM routing rules that are not per contact | "Anything starting 015 goes on the data SIM". Prefix rules, because that is how carrier pricing actually works | later |

---

## 6. Speed, specifically

Speed is not a phase at the end. It is a handful of decisions, and three of them are already in §3.5.

| Target | Number | How it is measured |
| --- | --- | --- |
| Cold start, icon to a usable dialpad | under 500 ms on your phone | `Activity.reportFullyDrawn()` plus a Macrobenchmark once there is a device in CI; until then, a stopwatch in the debug build |
| Keystroke to results | under one frame (16 ms) | `JankStats`, and a unit test on the query itself |
| Incoming call to a name on screen | under 250 ms from `onCallAdded` | log timestamps in the service, debug builds only |
| History scroll, 5,000 rows | 60 fps | `JankStats`; Paging 3 with stable keys |
| Contact list, 10,000 rows | first screen in under 300 ms | Paging 3 over Room, page size 50 |

**The index that makes T9 instant.** One table, `phone_key`, one row per key per number, an index on `key`. A keystroke is `SELECT … WHERE key = ?`, an equality lookup, which SQLite answers in single-digit milliseconds for tens of thousands of rows. No `LIKE`, no FTS, no ranking. Ordering is done in Kotlin on the small result set: exact key match first, then prefix match, then the rest, then by how often you call them.

**Loading without blocking.** The mirror is built by a worker the first time the app runs, and by a delta on every resume and every `ContentObserver` event. The dialpad does not wait for it: it renders, and search returns "no matches yet" for the half-second the index is still being built, then fills in.

**What stays off the main thread, always:** any `ContentResolver` call, any Room call, the role check, the SIM enumeration, contact photo decoding, the vault's crypto, and the whole mirror sync.

**What is deliberately on it:** the digit string, the keypad layout, and the in-call screen's state. Nothing else.

**Startup details that matter more than they look:** no `ContentProvider` of our own in the manifest (they are created before `Application.onCreate`), one `Initializer` for the object graph and nothing else, `windowBackground` set to the app's own colour so there is no white flash, the splash screen API for the same reason, and no `android:largeHeap`.

**Baseline profiles.** The right way is a generated profile from a Macrobenchmark run on a device. You have no device in CI, so v1 ships `androidx.profileinstaller` with a hand-written baseline profile covering the startup path (application, main activity, dialpad, the first query). It is weaker than a measured one, and it still helps. A measured profile is **later**, when there is an emulator on the runner or a spare phone.

**OEM battery killers.** The dialer role protects the app from most of it, but list the settings anyway: MIUI/HyperOS "autostart" and "battery saver: no restrictions", Samsung's "sleeping apps", Infinix/Tecno's "power marathon". A first-run card that names the two switches for the phone it is running on, with a button that opens the right settings screen.

---

## 7. Privacy and permissions

### 7.1 The order it asks

The order is the whole design. Asking for everything at once is how a phone app gets denied on the first screen.

| Step | Ask | When | Why it is asked here |
| --- | --- | --- | --- |
| 1 | The dialer role | First launch, after one screen that says what the app is | It decides what the rest of the app can be, and refusing it costs nothing but the in-call screen |
| 2 | `READ_CONTACTS` | When the contact list or search is first opened | The dialpad works without it; the list is the natural place to want names |
| 3 | `READ_PHONE_STATE` + `READ_CALL_LOG` together | When the history tab is first opened | They are asked as one because Android 9 ties them: the number in a call needs both |
| 4 | `READ_PHONE_NUMBERS` | When the line list is first opened | Only the SIM's own number needs it, and it is often empty anyway |
| 5 | `ANSWER_PHONE_CALLS` | First incoming call, from the in-call screen | Only meaningful with the role |
| 6 | `POST_NOTIFICATIONS` | After the first missed call | It is a request with an obvious reason at that moment |
| 7 | `USE_BIOMETRIC` | First time the vault is opened | Never at launch |

Every one of them has a "not now" that does not break the app, and every refusal leaves a row in Settings that explains what is missing and offers the ask again.

### 7.2 What happens when a permission is refused

| Refused | What still works | What the app says |
| --- | --- | --- |
| The role | Dialpad, own contacts, groups, codes, notes; calls hand off to the stock dialer | One banner: "Lephono is not your phone app yet. Calls will open in the stock dialer." With a button, and a "why" that lists the three things it loses |
| `READ_CONTACTS` | Dialpad, dialling by number, history by number, codes | "Names need contacts access." A card in the contact list, not a dialog at launch |
| `READ_CALL_LOG` | Everything except history | "The call log needs permission." History shows a card, not an empty list pretending you have no calls |
| `READ_PHONE_STATE` | Everything, on one line | Line picker hidden, line badge hidden. It must not look broken |
| `READ_PHONE_NUMBERS` | Lines without numbers | The line shows carrier and slot, the number field is blank and editable by hand |
| `ANSWER_PHONE_CALLS` | The in-call screen, with the system's own answer action | The in-call buttons that need it are disabled with a tooltip |
| `POST_NOTIFICATIONS` | Everything | The missed-call badge still counts; the notification is gone, and a line in Settings says so |

The rule: a refusal changes one area, never the whole app, and the app never shows an empty state that looks like "you have no data" when the truth is "I was not allowed to look".

### 7.3 The vault's threat model, honestly

The same model as Blife's vault, and the same honesty about what it does not do.

| Threat | Protected? | Why |
| --- | --- | --- |
| Someone picks up the unlocked phone and opens the vault | Yes | Biometric or device PIN, auto-lock after three idle minutes |
| Another app reads Lephono's database (root, backup, adb) | Yes, for the codes | Ciphertext only; the key is in the Keystore and cannot be exported |
| A screenshot, a screen recording, the recents thumbnail | Yes | `FLAG_SECURE` on the vault screen |
| The clipboard keeping a code after you copy it | Mostly | Marked sensitive on Android 13+, cleared after 30 seconds. On older Android the clipboard is readable by other apps; that is the OS, not us |
| A keylogger or a malicious accessibility service | No | Nothing an app can do about it. Say so, do not pretend |
| A rooted phone with a live attacker | No | The Keystore can be attacked on a rooted device |
| You uninstall the app, or change your fingerprints | **Codes are gone** unless you exported them | The key is destroyed with the app, and biometric enrolment invalidates a key that requires it. This is the one risk to say out loud: **export a backup before uninstalling** |
| A lost phone with a locked screen | Yes | The Keystore key does not leave the device |

Other privacy facts, stated plainly: no `INTERNET` permission in v1, so nothing can leave the phone even by accident; `android:allowBackup="false"` (or a backup rules file that excludes the database), so Google's backup cannot copy the vault off the device; no logs of phone numbers in release builds; no analytics, no crash reporting, no third-party SDK that phones home. If you ever want crash reports, that is a new decision, and it costs the no-INTERNET property.

---

## 8. Arabic and RTL

### 8.1 The rules

- Every string in `values/strings.xml` and `values-ar/strings.xml`, with the same keys. Missing keys fail the build (a lint check, like Blife).
- `android:supportsRtl="true"`, and the layouts are written so that nothing depends on a hard-coded left or right.
- **The dialpad never mirrors.** The 1-2-3 row stays 1-2-3, the dial button stays on the right, the digits read left to right. Force `LayoutDirection.Ltr` on the keypad and `TextDirection.Ltr` on the digit field, inside an RTL screen.
- Numbers display in Latin digits by default, with an option for Arabic-Indic (٠١٢٣). Input is always Latin digits; the app sends Latin.
- Dates use `DateFormat.getBestDateTimePattern(locale, skeleton)`, never a hand-built format.
- A name that mixes Arabic and Latin is displayed exactly as stored, and wrapped with `BidiFormatter` where it sits next to a number.

### 8.2 T9 over Arabic letters

This is the part with no off-the-shelf answer, so it is ours end to end. Two facts decide the design:

1. Arabic keypad layouts differ between keyboards and OEMs, so we never ask a keyboard which digits a letter maps to.
2. Arabic names are often stored in Arabic, typed in Latin ("Ahmed"), or both, and people search with whichever is in their head.

So: one mapping table, in one file in `core-model`, used for both the stored name and the typed query.

| Key | Letters |
| --- | --- |
| 2 | ا أ إ آ ب ت ث |
| 3 | ج ح خ |
| 4 | د ذ ر ز |
| 5 | س ش ص ض |
| 6 | ط ظ ع غ |
| 7 | ف ق ك ل |
| 8 | م ن ه و ؤ |
| 9 | ي ى ئ ء |

And for Latin names, the ordinary 2-9 mapping (abc=2, def=3, ghi=4, jkl=5, mno=6, pqrs=7, tuv=8, wxyz=9). Plus a third key: a rough Franco-Arabic transliteration, so "Ahmed" also produces the key for "احمد" (2384). The point is not linguistic accuracy; it is that a person typing one spelling finds the other.

Normalisation before any key is computed: strip tatweel (U+0640) and the harakat (U+064B to U+0652), unify `أ إ آ ٱ` → `ا`, `ى` → `ي`, `ة` → `ه`, `ؤ` → `و`, `ئ` → `ي`, drop spaces, punctuation and emoji. The same function runs on the stored name and on the query, so a mismatch is impossible by construction.

The cost: one extra row per key per number in `phone_key`, and a rebuild of the keys when the mapping table changes. Both are trivial.

### 8.3 Sorting and the alphabet index

- Sort with `Collator.getInstance(Locale("ar", "EG"))` at PRIMARY strength, which already treats `أ` and `ا` as the same letter and ignores diacritics. The collation key (`Collator.getCollationKey().toByteArray()`) is stored in `contact.sort_key`, so sorting is a `ORDER BY` on a blob, not a comparator call per row.
- The index rail is the 28 Arabic letters, with `ا` holding every alef form and `ه` holding `ة`. In an English UI it is A-Z.
- A name whose first strong character is Latin sorts in the Latin section; `Character.getDirectionality` decides, not a regex.
- Group headers in the list ("مفضلة", "أ", "ب"…) come from the same key, so the header and the row can never disagree.

---

## 9. The build

### 9.1 What the repo looks like

```
lephono/
  .github/workflows/build.yml
  .github/workflows/check.yml
  .github/workflows/release.yml
  gradle/libs.versions.toml
  gradle/wrapper/gradle-wrapper.jar
  build-logic/
  core-model/  core-data/  core-ui/  platform-telecom/
  app/
  keystore/lephono.jks        <- see 9.3, this one is load-bearing
  version.properties
  README.md                   (English, as always)
```

### 9.2 The workflow, with the two traps written into it

```yaml
name: build
on:
  push: { branches: [main] }
  pull_request:
  workflow_dispatch:

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4          # no `ref:`, see trap 1
        with: { fetch-depth: 0 }

      - name: Fix the wrapper bit
        run: chmod +x gradlew                # trap 2

      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: '17' }

      - name: Android SDK licences
        run: |
          SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
          yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses > /dev/null || true
          "$SDK/cmdline-tools/latest/bin/sdkmanager" \
            "platforms;android-36" "build-tools;36.0.0" > /dev/null || true

      - uses: gradle/actions/setup-gradle@v4

      - name: Assemble
        run: ./gradlew :app:assembleDebug --stacktrace

      - uses: actions/upload-artifact@v4
        with:
          name: lephono-${{ github.run_number }}
          path: app/build/outputs/apk/debug/*.apk
```

**Trap 1: the checkout SHA.** On Blife, every run died at the first step with `couldn't find remote ref <sha>:refs/remotes/origin/main`, before Gradle ever started. The cause is pinning the checkout to a commit: when the workflow (or the run) asks for a specific SHA that the remote cannot resolve, which happens when a repo is rebuilt by re-uploading, when a branch is rewritten, or when the run is triggered on a commit the remote does not have, checkout fails and everything downstream fails with it. The fix is to leave `ref:` alone. Checkout's default is the commit that triggered the run, which is always the right answer for a personal repo. Never write `ref: ${{ github.sha }}` here.

**Trap 2: the wrapper.** A zip uploaded through the GitHub web UI loses the executable bit on `gradlew`, and the first Gradle step then fails with `Permission denied`. `chmod +x gradlew` at the top of every job, and keep `gradle/wrapper/gradle-wrapper.jar` committed (not in `.gitignore`).

**Trap 3: the signing key, and this one costs data.** Every CI run gets a fresh machine, and the Android plugin generates a fresh debug keystore when it finds none. So every build is signed with a different key, and installing the new APK over the old one fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. The only way out is uninstalling, which deletes the database, which deletes the vault. Fix: commit one keystore and sign **both** debug and release with it.

```kotlin
android {
    signingConfigs {
        create("shared") {
            storeFile = rootProject.file("keystore/lephono.jks")
            storePassword = "lephono"
            keyAlias = "lephono"
            keyPassword = "lephono"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("shared") }
        getByName("release") { signingConfig = signingConfigs.getByName("shared") }
    }
}
```

The password in the repo is fine for a personal sideload: the key is not a Play key and there is nothing to protect but the ability to update your own app. If the repo is public, the consequence is that someone could sign an APK that your phone would accept as an update, the reason to keep the repo private, or to accept it.

**The SDK licence step** is the one that fails with `You have not accepted the license agreements` on a clean runner. Two lines: `yes | sdkmanager --licenses` and an explicit `platforms;android-36` / `build-tools;36.0.0` install, both tolerant of failure (`|| true`) because the image often already has them. This is exactly the step we learned on Blife, and it goes in from the first commit this time rather than being discovered.

**`check.yml`** runs `:app:testDebugUnitTest` and `:app:lintDebug`, uploads the reports even on failure, and is the job that keeps `core-model` honest (number parsing, T9 keys, collation, quiet hours). **`release.yml`** runs on a `v*` tag and attaches the APK to a release.

### 9.3 One push

The loop stays what it was: one zip, one push, one green run, one APK. `version.properties` holds `versionCode` and `versionName`; the artifact name carries the run number and the version, so two downloads are never confused. Because of trap 3, the second APK installs over the first, and the vault survives.

---

## 10. Risks and the honest tradeoffs

### 10.1 The big one: a third-party dialer is a second-class citizen

This is not a small caveat. On modern Android the stock dialer is not just another app: it is the app the OEM tested, it holds privileges a sideloaded app cannot hold, and several of its features are wired into the system in ways a replacement cannot reach.

| What you lose | Why | Can we get it back? |
| --- | --- | --- |
| The OEM's own caller ID and spam database (Samsung's, Xiaomi's, Truecaller's integration) | Those are licensed services inside the stock dialer, often with privileged access | **no**. Offline heuristics only (C21) |
| The OEM's call recording | Blocked for third-party apps since Android 10, and removed by the OEM for legal reasons in many markets | **no** |
| VoLTE / VoWiFi indicators and the carrier's own video calling button | Those live in the OEM's dialer and the carrier's IMS stack | **no** |
| RTT / real-time text | Needs a privileged integration | **no** |
| Emergency-call handling details | Emergency calls always route to the preloaded dialer, even with the role | Partly: we place them through `placeCall` so the handoff is clean |
| Android Auto | Auto uses the system dialer; a third-party dialer can join through the Car App Library, not by replacing it | **later**, and it is real work |
| Wear OS calling | The watch pairs with the system dialer | **no** |
| Some OEM "recent calls" surfaces in the launcher | They query the system log; the data is there but the surface is theirs | **no** |
| The role itself | Some OEM builds do not let a third-party app hold `ROLE_DIALER` at all | **device check, first thing** |

### 10.2 The other risks

| Risk | Honest assessment | Mitigation |
| --- | --- | --- |
| The role cannot be granted on your phone | Possible on some HyperOS/One UI builds. If so, the whole "replace the dialer" idea dies on that device | Phase 0 answers it before anything else is built |
| A non-default dialer cannot pick a SIM per call | Plausible; the API is documented for the default dialer | Tier 2 and 3 fallbacks (§5.2). Test in Phase 0 |
| The call log is partial for a non-default app | Possible | `call_index` keeps what we saw, so history is never empty, only incomplete |
| OEM kills the app and the ringtone does not play | With the role, Telecom binds the service and the app is usually protected; not guaranteed | The ringing metadata is the fallback: without it, the system rings and we lose per-contact ringtones but keep the call |
| Losing the vault on uninstall or a fingerprint change | Certain | Export first (M18). This is said on the vault screen, not in a doc |
| The mirror drifts from the provider | Normal | Rebuild is one worker, and the overlay is keyed by `lookup_key`, so a rebuild costs nothing |
| Effort | v1 as scoped is roughly 8 to 10 zips: dialpad and search, history, in-call, contacts and groups, per-contact customisation, lines, vault, themes and settings, then a speed pass | Phases in §11, each one installable |
| It becomes a second Blife | Real risk: the codes vault and the customisation can grow | The not-this list in §1.1 is the fence |

### 10.3 The fallback, if the role is refused

If your phone will not give Lephono the dialer role, the app is still worth having, and it changes shape rather than dying: Lephono becomes the app you dial **from**. The dialpad, T9, contacts, groups, per-contact customisation, lines, history, codes and themes all stay. What goes is the in-call screen, the missed-call notification and call screening. Calls hand off to the stock dialer with `ACTION_DIAL`, one tap from the dialpad. That is a smaller app, and it is still better than the stock dialer at everything except the call itself.

---

## 11. Build order

| Phase | What ships | What it proves |
| --- | --- | --- |
| 0 | Skeleton, CI, role request, dialpad, place a call, one line | **Go / no-go**: does the role work on your phone, and can a call be placed on a chosen SIM |
| 1 | Contacts mirror, T9 index, search, contact list | That search is instant over your real address book |
| 2 | History, missed handling, notification, in-call screen | That the app is a phone app, not a contact list with a keypad |
| 3 | Groups, per-contact customisation, themes, settings | The part you asked for |
| 4 | Lines: picker, per-line history, minutes ledger, plan budget | Two SIMs, honestly handled |
| 5 | The codes vault | الأكواد المهمة, locked, searchable, out of the log |
| 6 | Speed pass, backup, one-handed layout, polish | The version you keep |

Each phase ends with an APK that installs over the last one and a zip you push. Nothing in a later phase changes a table from an earlier one without a migration.

---

## 12. Decisions I need from you

1. **Package name.** `com.lephono.app`, or stay in the family as `com.bisto.lephono`?
2. **Minimum Android.** 29 (Android 10) makes the role API uniform and is what I recommend; 26 is what Blife used, and it means a second code path for the role.
3. **Who rings the phone.** Lephono itself (full per-contact ringtones and vibration, our own ring screen) or the system (simpler, less to go wrong)? I recommend Lephono rings.
4. **Arabic-Indic digits** in the interface, or Latin digits everywhere?
5. **Vault unlock**: every time it opens, or once per session with a three-minute idle lock?
6. **Groups**: Lephono's own only (the phone's groups shown read-only), or should a group also be written into the phone's contacts so other apps see it?
7. **The one messaging exception**: yes or no to a canned SMS reply on a missed call (C13)? It is the only place messaging enters the app.
8. **Which five of the ideas in §5.6** you want in v1, if any. My own order would be M3 (night rules), M2 (call-back queue), M4 (save from the log), M12 (recharge patterns), M7 (silence unknown at night).

Nothing gets built until you have crossed out what you do not want.
