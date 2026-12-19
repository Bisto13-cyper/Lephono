# Lephono

A phone app for one person: contacts, a dialpad, the lines, the messages that arrive,
and the codes you keep needing. Dark first, Arabic and English, everything on the
device.

Kotlin, Jetpack Compose, Material 3. Package `com.lephono.bisto`, minSdk 29, targetSdk 35.
No network permission is requested at all.

## What is in this build (1.0.0)

Four tabs, each with its own settings behind the gear in the top bar.

**Contacts.** Reads the phone's own contacts through `ContactsContract`, with groups
(the phone's groups read-only, Lephono's own groups creatable), favourites, search over
Arabic and English names, and a per-contact screen with colour, ring mode, default line,
note and group membership.

**Phone.** A dialpad with T9 search over names and numbers, computed locally: Arabic
letters map through Lephono's own table, Latin names through the usual 2-9 mapping, and
a transliteration key so `Ahmed` and `احمد` meet. Long-press `0` for `+`, long-press the
call button to delete a digit. A code (`*100#`) runs as USSD instead of a call, so it
never lands in the call log.

**Messages.** Conversation list and thread view read from the SMS provider. Read-only in
this build: sending needs a role decision and is not wired.

**Recent.** Call history from the system log with All / Missed / Incoming / Outgoing
filters, and the Important codes card at the top: a small vault for USSD codes, PINs and
door codes, encrypted with AES-GCM under a key in the Android Keystore, opened with the
screen lock, searchable, copyable (the clipboard clears after 30 seconds).

**Settings.** Theme (dark, black, light), accent, density, digit style, contacts options,
and the dialer role with an explanation of what it adds and what keeps working without it.

## What works without the dialer role

Everything above. Calls are placed with `ACTION_CALL` (or `ACTION_DIAL` if the call
permission is refused), so the stock dialer draws the call.

With the role, Lephono places calls through `TelecomManager.placeCall` and draws its own
in-call screen (answer, end, mute, speaker, timer). The role is requested from Settings,
never on first launch, and the app re-checks it every time it comes to the foreground.

## What needs a device to confirm

- Whether the role can be granted at all on your phone (some OEM builds refuse it to
  third-party apps). Settings says so plainly when the role is unavailable.
- Per-call SIM choice. This build lists the SIMs and shows a per-contact default line, but
  it places the call on the system's default account.
- USSD replies. `sendUssdRequest` depends on the carrier; the app shows what comes back.
- The in-call screen. It compiles and it follows the documented `InCallService` contract,
  but it has not been run against a real call.

## Build it

Requirements: JDK 17, Android SDK with platform 35 and build-tools 35.

```bash
./gradlew :app:assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest  # 15 unit tests over numbers, T9 keys and search
./gradlew :app:lintDebug
```

`local.properties` is not in the repository; Android Studio writes it with your SDK path,
and CI uses the SDK the runner already has.

## Put it on GitHub

```bash
git init
git add .
git commit -m "Lephono 1.0.0"
git branch -M main
git remote add origin git@github.com:<you>/Lephono.git
git push -u origin main
```

Three workflows run from `.github/workflows`:

- `build.yml` on every push to main and every PR: assembles the debug APK and uploads it
  as an artifact named `lephono-debug-<run number>`.
- `check.yml`: the unit tests and lint, with the reports uploaded even when a job fails.
- `release.yml` on a `v*` tag: builds the release APK and attaches it to the release.

Notes that cost time on Blife, already handled here:

- **Checkout has no `ref:`.** Pinning it to a commit SHA is what produced
  `couldn't find remote ref <sha>:refs/remotes/origin/main`. If a run ever fails with
  `unable to resolve action`, change `actions/checkout@v7` to `actions/checkout@v4`.
- **`chmod +x gradlew`** runs before Gradle, because a zip uploaded through the web UI
  loses the executable bit.
- **The SDK licence step** (`yes | sdkmanager --licenses`) runs before the build, and the
  platform and build-tools are installed explicitly.
- **The keystore is committed on purpose.** `keystore/lephono.jks` is a debug signing key kept in the
  repository deliberately, so that every build from CI and from your machine is signed with the
  same key and consecutive APKs install over each other. It is not a Play key and protects nothing
  but the ability to update your own app.
- **The keystore is committed** (`keystore/lephono.jks`, password `lephono`) and signs both
  debug and release. Without that, every CI run generates a fresh debug key, and the new
  APK cannot install over the previous one (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) without
  uninstalling, which deletes the database and the codes vault.

## Install

Download the artifact zip from the run page, unzip it, and open the APK. Android asks
once about installing from this source. Later builds install over the first one and keep
your data, because they are signed with the same key.

## Layout

```
app/src/main/java/com/lephono/bisto/
  core/       numbers, T9 keys, models, search (no Android imports)
  data/       contacts, call log, SMS, SQLite store, vault crypto, preferences
  platform/   role, placing calls, USSD, SIMs, InCallService
  ui/         theme, components, four screens, contact detail, codes, settings, in-call
app/src/test/ 15 unit tests over core/
```

The store is a small `SQLiteOpenHelper` rather than Room: five tables, and Room would put
KSP in every build. The schema matches the architecture document, so moving to Room later
is a mechanical change.


## What is new in 1.1.0

- **Both roles are offered and explained in Settings**: the phone role, with a fuller
  InCallService, and the messaging role, with the full default-SMS surface (SENDTO
  activity, respond-via-message service, SMS_DELIVER and SMS_DELIVERED receivers, and a
  WAP push receiver). When a role cannot be granted the app says so and keeps working.
- **Themes**: Dark, Black, Dark blue, Midnight, Light, plus **a theme per tab**.
- **Settings apply immediately.** Every setting lives in one StateFlow, so the screen
  repaints in place instead of after you leave it.
- **Arabic-Indic digits** across the dialpad, the call log, contact numbers and message
  times.
- **Contacts you can edit**: add a contact, rename one, and add a number, all through the
  system provider.
- **Recent, long press**: call again, WhatsApp, Telegram, save to contacts, copy, delete.
- **Messages send**: a compose row in every thread, plus a SENDTO compose screen that
  answers links and the share sheet. Opening a thread marks it read when the app is
  allowed to.
- MMS is still not handled: with Lephono as the messaging app, a picture message will not
  appear. Settings says that before you grant the role.


## What is new in 1.2.0

- **Contact photos**: tap the avatar on a contact to pick an image. It is shrunk, written
  into the contact in the system provider (so other apps see it too), cached for the
  lists, and falls back to initials.
- **Two tabs in Contacts**: Numbers, and Groups. Groups lists the phone's groups with
  counts and opens the members.
- **Richer contacts**: a birthday and links stored in the provider, every number with its
  own type badge, WhatsApp and Telegram next to Call, and an export of the contact as a
  vCard file.
- **Multi-select**: long-press a contact to start a selection, add the selection to a
  group, or delete with a confirmation and an undo that puts the name and the first
  number back.
- **Backup in Settings**: back up Lephono's own data (settings, per-contact colours and
  ring modes, groups) as a readable JSON file, restore it, and import contacts from a
  vCard file. The system picker chooses where the file goes, and the file says what is
  inside it. The codes vault is deliberately excluded: its key cannot leave the device.

## Known gaps

- No MMS, no swipe-to-delete, no per-contact ringtone (needs the role to ring).
- Undo after a contact delete restores the name and the first number only, not photos, groups or history.
- No call-back queue, no night rules, no speed dial yet: they are in the architecture
  document as v1 ideas that did not make this build.
- The in-call screen has no dialpad, no hold and no conference view yet.
- Contact photos are not loaded; avatars are initials with a per-contact colour.
