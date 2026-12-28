# Lephono

A phone app for one person: contacts, a dialpad, the lines, the messages that arrive,
and the codes you keep needing. Dark first, Arabic, English and Deutsch, everything on the
device.

Kotlin, Jetpack Compose, Material 3. Package `com.lephono.bisto`, minSdk 29, targetSdk 35.
The only network use is Google Drive backup/restore (INTERNET permission, the owner's
chosen Google account, `drive.file` scope — files Lephono itself created). Nothing else
leaves the device; see "Google Drive backup" below.

## Google Drive backup (Batch D)

Backup Manager has a real Google Drive card: choose a Google account (Android's
account chooser), back up now, list importable Drive backups, restore one through the
same selective-restore checkboxes as a file restore, automatic backup on the scheduled
interval, last success/error, progress with cancel. Transport is the Drive REST API v3
over HttpURLConnection — no Play services / Google Sign-In SDK dependency. Only the
`drive.file` scope is requested, so Lephono can see only backups it uploaded itself;
each carries a SHA-256 in its Drive appProperties and a download that fails the
integrity check, is not a Lephono backup, or is from a newer Lephono restores nothing.
An identical backup already in Drive is not duplicated; an older-than-last-backup
restore warns before applying. Sign-in cancel/failure is reported as such. No OAuth
token is stored.

**Setup step still needed (honest limit):** Google only issues Drive tokens to an app
registered in a Google Cloud project. Exact steps for the owner (console.cloud.google.com):
1. Create/select a project, then APIs & Services → Library → enable **Google Drive API**.
2. APIs & Services → OAuth consent screen: External, app name Lephono, your support/
   developer email; add the scope `https://www.googleapis.com/auth/drive.file`; while
   the app is in Testing, add your own Google account under Test users (only test
   users can sign in until it is published/verified).
3. APIs & Services → Credentials → Create credentials → OAuth client ID → **Android**,
   twice: package `com.lephono.bisto` with the **release** keystore certificate SHA-1,
   and package `com.lephono.bisto.debug` with the **debug** keystore certificate SHA-1
   (SHA-1 from `keytool -list -v -keystore <keystore>` or Gradle `signingReport`; the
   two keystores are the ones in GitHub secrets — never commit them or their passwords).
   No client ID/secret goes in the repo and no `google-services.json` is needed: Android
   matches package + SHA-1 itself.
That registration does not exist yet, so until it is done Google may refuse sign-in;
the app shows the refusal verbatim and never fakes a backup. Local file
backup/restore keeps working regardless. Drive is a backup destination only
(signed-in, in Backup Manager); it is not a contact/file import-export route.

SIM badges can now pin a text label (SIM/eSIM/Dual/2G/3G/4G/5G/LTE/VoLTE/Calls/Data/
Internet/Personal/Work/Travel) next to the shape/colour; Android-detected eSIM and
current network type are shown separately and never overwrite the owner's label. A
manual SIM number is always editable per subscription, labelled as entered-by-you,
shown instead of the unreliable OS number, validated, and never blanked by sync or a
restore. In messages, phone/USSD recognition covers more separators (slash, NBSP,
parenthesised country code/trunk zero, Arabic-Indic and fullwidth digits, spaced and
fullwidth USSD), short hotlines with explicit context, and order/date disambiguation;
tapping a number confirms with a SIM choice, and a USSD code runs only from its Run
button on the picked SIM.

## 1.9.21-debug

Next-development batches on 1.9.20: contacts CSV import with preview/
selection and duplicate handling, relationship-graph focus/search with
undo/redo, the general Tree Builder with its Relationship Manager,
Recent's Voicemail / Quick contacts / Talk time tabs, Theme Manager in
App and each section, real Google Drive backup/restore with selective
restore (see "Google Drive backup" above — INTERNET is the only new
permission, for Drive only), nine-slot Speed Dial, SIM/network badges
with manual SIM numbers, better message phone/USSD recognition, and
the Clear History and dialer-cursor fixes. Backup also now covers the
Family Tree and message drafts the Memory wipe clears.

## 1.9.20-debug

Messages Module. Conversation list: unread badge/highlight, mute
indicator, long-press multi-select with bulk archive/pin/mute/delete
(delete is a real provider delete with confirmation and an honest
refusal message when Lephono is not the default SMS app), search chips
for OTP codes / Links / Starred, search hits jump to and highlight the
message in its thread, and a new-message composer with several
recipients — each gets an individual SMS in their own conversation
(not group MMS; MMS is labelled not supported in Settings and thread
options), with per-recipient success/failure reported. Thread: live
refresh from SMS events + provider observer (notification cancelled and
thread marked read on open), avatar header, day separators, pinned
messages strip, in-conversation search with jump/highlight, SIM badge
per bubble when Android recorded one (details say unavailable
otherwise), Delivered only on a confirmed delivery report,
character/SMS-part count, and a SIM selector before sending. Smart
recognition highlights OTP codes, phone numbers, links, emails,
tracking numbers, dates, amounts, USSD codes, addresses and technical
codes on-device (raw text never altered or uploaded); tapping a span
offers copy/open/call/email actions and USSD is copy-only, and an OTP
copy chip sits under the bubble. Long-press a bubble for Copy, Forward
(into the chosen conversation's draft), Share, Reply (quoted into the
draft), Star, Pin, Delete, Details, Select (multi-select
copy/share/star/delete) and Select text for partial handle selection.
Settings > Messages is now fourteen tap rows, each its own screen:
Notifications, Sound, Preview, Vibration (Android channel-controlled,
labelled as such), Bubble Style/Appearance, Text Size, Bubble Colors,
Default SIM, Draft Behavior, Smart Recognition (per-kind toggles),
Copy & Selection, Privacy, Blocked Senders and Group Messages.
Backup v4 carries message meta, conversation meta and message groups
with the messages section (group background image files stay on the
device).

## 1.9.19-debug

Bug/QA batch. Messages: thread header actions moved to an overflow
menu (no more letter-wrapped Archive chip), thread anchored to the
bottom, composer always visible above keyboard/nav. Drafts are
per-conversation, persisted, and cleared only after a send is
accepted. Sent messages are written to the SMS provider (OUTBOX ->
SENT/FAILED) with a persisted local record, real sent-result
tracking, Sending/Sent/Not sent status (never fake Delivered),
friendly failure reasons, and Retry/Edit on failed bubbles without
duplicates. Recent rows are opaque with icon-only swipe actions, so
"Send a message" no longer overlaps time/info. Each call shows the
SIM used (history + details) from CallLog account/subscription data
mapped to SIM Management identities, with an honest unavailable
state instead of guessing. Contact detail: tap a phone number to
copy it, long-press other fields for Copy. Avatar initials never
draw over a photo and auto-size inside the circle.

## 1.9.18-debug

Hidden groups no longer appear in Contacts > Groups at all (manage
them only in Settings > Show or hide groups). Every history list
(Phone History, Recent calls, Recent Activities, USSD history in
Settings/Diagnostics, contact interaction history) has a one-click
toggle header to close/open the list. The Phone number entry stays
focused so its blinking cursor is visible while writing. Settings >
Reminders can now add a reminder (title, day/time, quick minutes),
not just list them. A USSD code that fails inside Lephono goes
straight to the system dialer silently, with no explanatory note.
Settings scroll is per-screen: each category/item keeps its own
position, Back still returns exactly where you were.

## 1.9.17-debug

Settings is now tap rows only, at every level: main Settings shows
category rows (App / Contacts / Phone / Messages / Recent / Notes)
plus About as a distinct final row; tapping a category shows its item
rows (title + summary + chevron); tapping an item opens that item's
own sub-screen with its controls. Nothing expands inline in Settings
any more — no toggles, sliders, buttons, lists or long text outside a
sub-screen. This includes "Show or hide groups" (full group list,
per-group switches, Select all / Hide Selected / Show Selected) and
Import/Export (VCF/CSV actions, duplicate dialog; no Drive import/export),
plus language/digits, contacts display, reminders, phone/SMS roles,
gestures, recording, post-call, call screen, screening, message
groups, blocked, recent and notes options, each in its own screen.
Back walks item -> category -> main Settings and never exits the app
from a sub-screen; the navigation stack and scroll positions are
hoisted in MainActivity (rememberSaveable), so returning from a
sub-screen lands exactly where you left, even if Settings was
disposed meanwhile. Opening Settings from a tab starts in that
tab's category. Behaviour and stored data are
unchanged. (1.9.16-debug was the compile fix for the 1.9.15 change
request.)

## 1.9.15-debug

Post-delivery change request (18 items): Blocked label + Blocked tab in
Contacts (removed from Recent); field-level tags per phone/email;
contact View Mode vs Edit Mode; group members + show/hide in group
settings; graph zoom LOD/readability, top Add/notes removed; Phone
History (calls + USSD, tap restores input only); Recent Activities tab;
Messages groups with + button; Notes Add via contact picker; in-call
note Save fixed (persists to Notes with contact context); independent
Family Tree; dialpad entry cursor/selection/long-press clear; theme
editing only in Theme Manager; backup only in Backup Manager; About at
Settings bottom; Speed Dial dedicated screen; Bubble Style honesty
(allowEmbedded, real system allowance, Standard fallback explained).

## 1.9.14-debug

USSD FAILURE -1 fix, layered: supplementary-service MMI and
call-forwarding codes (*#21#, #21#, ##002#, **21*number#, *21*number#)
are not USSD — sendUssdRequest rejects them (-1; -3
USSD_ERROR_NOT_ALLOWED on Android 17 QPR2 for forwarding) — so they now
go straight to Telecom MMI handling like the stock dialer. Plain carrier
codes (*100#) still run in Lephono; if the carrier returns -1/-2 the
code automatically falls back once to the Telecom/system session after a
short delay (-3 falls back to ACTION_DIAL confirmation, per Android 17
guidance). Timeouts never auto-retry (the request may still land).
Only one USSD request runs at a time; a second is named SESSION_BUSY
instead of failing as a fake carrier rejection. History records the
failure code and the fallback. Carrier/OEM may still reject a code on a
given SIM (wrong line, VoLTE/IMS, retired code) — retry-other-SIM stays.

## 1.9.13-debug

Backup gap closed: export, selective restore and scheduled backup now
include tags (global and contact-local definitions, assignments,
phone/email field attachments), notes (Notes section, call notes, timed
in-call notes, callmarks) and SIM identities (labels/colours/default,
per-contact line prefs) — everything the Memory Management wipe clears,
so wipe -> restore no longer loses them. Restore merges (nothing
existing is removed); SIM identities reattach by ICCID hash, then
subscription id, then carrier+number, and unmatched identities are kept
and reported. Old v1/v2 backups still restore.

## 1.10.0

Versioning continues 1.10, 1.11, ... (no 2.0 yet).
USSD fixed: the system-dialer fallback no longer loops back into Lephono
itself (Telecom placeCall with the chosen SIM, else a pinned non-Lephono
dialer); codes vault requests CALL_PHONE, human error messages, retry on
the other SIM, service codes handed off, USSD history on the dialpad and
in Settings -> Diagnostics.
Settings gains Contacts data (VCF import/export) and Show or hide groups:
every group shows its source (Google account / device / SIM / Lephono /
other account) and where it is saved; hidden groups leave Contacts but
stay manageable in Settings.
Contact editing is staged: Add opens a new inline editable field (no
popups), nothing is saved until Save, then a Saved confirmation shows;
leaving with unsaved changes asks first. Tags are managed in Settings
(name/colour) and used in add/edit, filtering and detail chips. Birthday
uses a date picker with optional year, age and reminder toggle. Old
device-photo contacts edit across all raw contacts, with a Lephono-local
photo fallback when the account refuses.
Links in contacts, messages and notes open in the browser/app (safe
schemes only). Reminders use Today/Tomorrow/Next week chips + time
picker, with an edit/snooze/delete list. Custom colours apply
immediately everywhere (theme builder, accent, SIM, conversation,
per-contact).

Device checklist: run a USSD code on each SIM (and from the codes vault),
retry-on-other-SIM, USSD history; import/export VCF from Settings; check
group source badges and hide a Samsung/Google group; add contact fields
inline, discard unsaved, save and see Saved; create a tag in Settings and
filter by it; yearless birthday + reminder; open a link from a message;
edit an old contact's photo; change custom colours and watch them apply.

## 1.9.0

Post-call bar: when a call ends, a bar above the tab bar offers recall (same
SIM), close, block, notes/bookmarks (tap one to play the recording from that
offset), the mic recording, return-to-app and remind-me, then dismisses
itself (Settings → Phone: on/off, dismiss after 5/12/20/30s or never, skip
very short calls, skip blocked numbers; opening a dialog pauses the
dismiss). The same actions ride a notification (recall / block / remind /
close) when you have already left the app.
Fast reconnect: a call that dies of an explicit network/error cause (not an
ordinary hangup) arms a reconnect prompt with a countdown (5/10/15/30s, or
manual-only) that redials the same number on the same SIM unless cancelled —
it shows even when the post-call bar itself is off. The Phone tab also shows
a one-tap "recall last call" chip (name/number/SIM) above the keypad,
falling back to the latest call-log row when Lephono did not handle the call.
In-call More gains Add callmark (bookmark at this second, linked to the
recording offset when recording) and Write note (Save stamps the offset,
number and SIM; several notes per call are all kept).
Smart search on the dialpad: typing 2+ digits searches contacts (T9),
recents, call notes (including timed notes taken during a call) and unknown
numbers in one ranked list, with All / Contacts / Recents / Notes / Unknown
filter chips; tap a hit to fill the number, tap the phone icon to call.
Unknown numbers carry a local knowledge line (original carrier, region,
country, spam risk) — computed on-device from prefix tables and call history,
no network.
Call details: the ⓘ on a Recent row (or Details in its long-press menu)
opens the full call — unknown-number knowledge card (country, region,
original carrier, type, spam risk with reasons, first seen, times called,
block / save-contact-with-name / copy / search suggestions),
start/end/duration/type/SIM-used/carrier, that call's own notes, timed
notes and bookmarks (tap to play the mic-side recording from the linked
recording offset; a mark dropped before recording started cannot seek),
and the recording player when one was kept for that call.
Recent rows for unknown numbers get an Unknown badge, and the reminder
dialog gains 5m / 30m / 2h choices next to 15m / 1h / tomorrow; the
reminder notification itself carries Call / Snooze 10 min / Dismiss.

Device checklist: end a call and use the post-call bar (recall keeps the
SIM; bar auto-dismisses; short/blocked calls skip it when set), drop a call
and reconnect inside the countdown, redial-last chip on the Phone tab,
smart-search each filter chip including a note word and an unknown number,
open call details for a known and an unknown number, play a recording from
a bookmark, add/delete a note and a bookmark, reminder snooze choices fire.

## 1.8.0

Contacts: emails everywhere, VCF export/import (single + all, duplicate merge/skip),
custom fields, birthday + custom reminders, relations, per-contact SIM/background/photo/
ringtone, sorting, hidden contacts, full interaction-history timeline.
Messages: smart search (content/number/date), pin, archive, per-conversation colours,
bubble styles + Android Bubbles notifications.
General: recent-activity feed, quick contacts, widgets (quick contacts / dialpad / recent),
custom theme builder + accent palette, icon packs + per-tab icons, biometric/PIN app lock,
Google Drive backup (real sign-in, `drive.file` scope — see above; INTERNET is used
for Drive only, and Drive is not an import/export destination) plus local file
export via the system SAF picker, full selective restore, App backup by section
(Graph / Tree / Contacts / Themes / Messages / Notes / App settings / Recents,
each with its own export/import; section imports also work from old full
backups), scheduled backup to a picked folder and/or Drive.
Settings managers: Permissions, Default Apps, SIM, Notifications, Storage, Theme, Icons,
Backup, Diagnostics (+ redacted report export), Feature Toggles, App Lock.

Device checklist: unlock gates, bubble on incoming SMS, widgets, scheduled backup folder,
VCF import duplicates, reminder firing, hidden contacts stay hidden.

## What is in this build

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

**Messages.** Conversation list and thread view read from the SMS provider, a compose row in
every thread, and a SENDTO screen that answers links and the share sheet. The thread header
says which state the messaging role is in on this phone: held, or not held yet.

**Recent.** Call history from the system log with All / Missed / Incoming / Outgoing
filters, and the Important codes card at the top: a small vault for USSD codes, PINs and
door codes, encrypted with AES-GCM under a key in the Android Keystore, opened with the
screen lock, searchable, copyable (the clipboard clears after 30 seconds).

**Settings.** Each tab's gear opens that tab's own settings: theme (dark, black, light,
dark blue, midnight), accent, density, digit style, the tab's own options, and the role that
belongs to it, with an explanation of what the role adds and what keeps working without it.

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

## What is new in 1.3.0

- **Settings belong to their tab.** Contacts, Phone, Messages and Recent each open their own
  settings, and the theme chips live in each tab's card. There is no shared theme card any
  more: the theme you pick in Messages changes Messages, and the one you pick in Phone
  changes Phone.
- **Add contact is a page, not a dialog.** It opens full height like a contact you already
  have: a name field, number fields you add one at a time, and Save. Back leaves without
  writing anything.
- **Groups look like folders.** The Groups tab is a two-column grid of folder cards with
  the picture, the name and the member count. The button at the bottom creates a group with
  a name and an optional picture; the picture is copied into the app's own storage, so the
  card keeps it after the original is deleted.
- **The keyboard no longer covers the send button.** Messages, Contacts, Phone and Recent
  each handle the keyboard inset, so the compose row sits above the keyboard and above the
  tab bar instead of under it.
- **The call button places a call.** The number is reduced to digits before it goes into the
  `tel:` URI, which is what made the button do nothing when the number was formatted with
  spaces. The first tap asks for the call permission; if it is refused the same tap opens
  the stock dialer with the number filled in. The call never depends on the dialer role.
- **Recent is editable.** Long-press an entry to start a selection, then call again, save the
  numbers to contacts, send a message, open WhatsApp or Telegram for a single entry, copy
  the numbers, or delete. Deleting from the system call log can be refused by the phone, and
  the app says so instead of pretending it worked.
- **The phone tells you why the role is refused.** The Phone settings card has a
  "check what the phone is missing" line: it tests the role, the dial intent, the in-call
  service and the three permissions one by one and marks each. When the system refuses the
  role, that list is the difference between "this phone will not do it" and "one permission
  is off".
- **The in-call screen has a dialpad and hold.** Digits send real DTMF tones, and the hold
  button holds and unholds the call.

## What is new in 1.4.0

- **The contact page looks like the phone's own contacts app.** A full-width header with a
  116dp photo, the name in a large line and the primary number under it, then a row of round
  actions: Call, Message, Edit, Share (a vCard file), with WhatsApp and Telegram beside them.
  Tapping the photo still picks a new one.
- **The Groups tab stays in the Groups tab.** It keeps its own state, a group opens its
  members in place instead of jumping back to Numbers, your own groups take members from
  inside the group, and the gear in that tab opens the Groups settings with its own theme.
- **Arabic digits work.** `٠١٢٣` and the Persian forms are now read as digits everywhere:
  the dialpad, the search, the call log and the `tel:` URI. The dialpad shows Arabic digits
  when the digit style is Arabic, and an Arabic phone starts with that style already on.
  Before this, an Arabic numeral survived as a numeral, so the number never matched a
  contact and the dialer refused the call.
- **The phone role is on the Phone tab, not buried in Settings.** A card at the top says
  whether Lephono is the phone app, with the request button, a Default apps button for phones
  that hide the role prompt, and the requirement list (dial intent, in-call service, the three
  permissions) marked one by one. The role request now falls back from the role prompt to the
  default-dialer screen to the default-apps screen instead of failing silently.
- **Messages has groups and organisation.** All and Groups sub-tabs; the groups are the same
  groups as Contacts, each showing how many conversations it holds; opening a group lists its
  conversations in place; long-press a conversation to put it in a group or take it out.
- **Calls no longer depend on the role or the permission.** The number is reduced to ASCII
  digits before the intent, the first tap asks for the call permission, and a refusal still
  opens the stock dialer with the number filled in.

## What is new in 1.5.0

This round is features taken from the dialers people actually use. Each one says where it
came from, so it is easy to tell my own ideas from theirs.

- **Favourites on the Phone tab.** Starred contacts sit in a row above the dialpad, one tap
  to call. *(Phone by Google, Fossify Phone.)*
- **Speed dial 1-9.** Long-press a digit on the dialpad to call the number assigned to it,
  and set those numbers in the Phone tab's settings. Slot 1 is the voicemail slot, the way
  stock dialers do it, but the number is yours to type. *(Fossify Phone, Simple Dialer, and
  the dialer on One UI and MIUI.)*
- **Blocked numbers.** Block from a call in Recent or from a contact. A blocked number is
  hidden from Recent and refused when dialled, with a message that says why. The list is in
  the Recent tab's settings, with an unblock next to each number. *(Fossify Phone and
  Truecaller for the block list; the honest limit is mine: stopping a blocked number from
  ringing needs the phone role, so this build cannot do that part.)*
- **Missed-call badge.** The Recent tab carries a count of missed calls you have not opened
  yet, so a missed call is visible from any tab. *(Phone by Google, One UI.)*
- **Paste a copied number.** When the clipboard holds a number, the dialpad offers it in one
  tap instead of making you retype it. *(My own idea.)*
- **Arabic digits on an Arabic phone.** The digit style now starts on for an Arabic phone
  instead of defaulting to Latin. This is a fix, not a feature: 1.4.0 read the setting but
  the stored default still said Latin.

Deliberately not in this build, with the reason:
- Call recording *(ACR, Truecaller)*: recording a call needs the phone role or a capture
  path the system restricts, and a recorder that records nothing is worse than none.
- Spam and caller identification *(Truecaller, Phone by Google)*: it needs a lookup over the
  network, and Lephono asks for no network permission at all. That trade stays.
- Call screening and automatic blocking of incoming calls *(Phone by Google)*: a separate
  role the owner has to grant, and this round leaves the role question alone.
- Missed-call reminders, call-log grouping and swipe-to-call *(Phone by Google, One UI)*:
  worth doing, but they need their own pass so this one stays green.

## Known gaps

- No MMS, no swipe-to-delete, no per-contact ringtone (needs the role to ring).
- Undo after a contact delete restores the name and the first number only, not photos, groups or history.
- No call-back queue, no night rules, no speed dial yet: they are in the architecture
  document as v1 ideas that did not make this build.
- The in-call screen has no conference view and no call waiting controls yet.
- A contact with no photo still shows initials on a per-contact colour; a photo appears only
  once you pick one.


## What is new in 1.6.0 — default dialer completion

Lephono now meets the documented Android default-phone requirements and asks for the
roles properly, without refusing or failing silently:

- **Default dialer (ROLE_DIALER).** Handles `ACTION_DIAL` with and without a `tel:` number,
  `ACTION_CALL`/`VIEW tel:` (the number is prefilled on the dialpad), and declares a full
  `InCallService` (`BIND_INCALL_SERVICE` + `IN_CALL_SERVICE_UI`, phoneCall foreground type,
  full-screen incoming notification with Answer/Reject). In-call: call waiting
  (answer-and-hold / reject second call), conference merge/swap/split, hold, DTMF keypad,
  add-call, SIM account picker, audio routes (earpiece/speaker/wired/Bluetooth), proximity
  screen-off at the ear. Emergency calls still go through `TelecomManager.placeCall`, so the
  system dialer handles them as Android requires.
- **Call screening (ROLE_CALL_SCREENING).** True incoming blocking before ringing:
  blocklist reject, private/unknown/spam-prefix/international rules (allow / silence /
  reject), contacts always ring, repeat-caller bypass, and a screening log — all local,
  no network. Request it in Phone settings; holding the dialer role also activates it.
- **Dual SIM.** Per-call SIM chips on the dialpad, per-contact remembered line honoured when
  calling from the contact, SIM labels/colours. If a line cannot be mapped to a phone
  account, Lephono omits the account instead of dialling on the wrong SIM.
- **Recents.** Same-number/same-day grouping with expand, swipe to call/message, call notes,
  call-back reminders, missed-call repeat reminders, talk-time statistics.
- **Voicemail.** Visual voicemail is carrier/signature-restricted on Android, so Lephono
  shows the list only if the provider serves it, and otherwise offers call-voicemail
  (carrier number or speed-dial 1) with the limit explained in-app.
- **Gestures (opt-in, off by default).** Flash torch on incoming, flip face-down to silence,
  shake to answer.
- **QR contact share** (vCard QR, ZXing), **Deutsch** UI + in-app language picker
  (System/English/العربية/Deutsch), custom accent colour by hex.
- **Call recording is deliberately omitted**: Android 10+ blocks third-party call-audio
  capture for non-system dialers on most devices, and consent law varies; a recorder that
  captures only your own voice or nothing would mislead. The settings card says this plainly.
  No stealth recording, ever.

### Default-dialer checklist (device test)

1. Install 1.6.0 over 1.5.0 (same signing key, data kept).
2. Phone tab → request the phone role → accept. If the prompt is hidden, use
   Default apps → Phone app → Lephono. The diagnostics list marks each requirement.
3. Phone settings → request the screening role (Caller ID & spam) if you want blocking
   without/with the dialer role; block a test number and call yourself from it — it should
   be rejected before ringing and appear in the screening log.
4. Incoming call: full-screen UI over lock screen, Answer/Reject from notification,
   flip-to-silence / shake-to-answer if enabled, flash if enabled.
5. During a call: hold, DTMF, speaker/Bluetooth route, add call, second incoming call
   (answer & hold, then swap/merge), proximity blanking at the ear.
6. Dual SIM: pick SIM 2 on the dialpad and call; set a contact's line and call from the
   contact — both should leave on the chosen SIM.
7. Tap a `tel:` link in another app — Lephono opens with the number prefilled.
8. Recents grouping/swipe/notes/reminder, QR share from a contact, Deutsch + custom accent.

Known limits: OEM builds may still refuse roles to third-party apps (the diagnostics card
shows which requirement fails); conference merge/swap depend on carrier capability flags;
visual voicemail needs carrier provisioning; in-call labels are English for now.

## What is new in 1.7.0 — SIM/USSD, call screen, contacts & blocking

- **SIM selector + USSD.** With more than one line, the dialpad shows a SIM
  selector beside the call button (tap cycles Auto → SIM 1 → SIM 2 → Auto,
  long-press lists each line's name/number; the choice is remembered and a
  removed SIM falls back to Auto). A code like `*011#` runs as USSD on the
  selected line through `TelephonyManager.sendUssdRequest` — it never becomes
  a voice call or a call-log row. Carrier replies (including menus, with a
  reply field), rejections, timeouts and permission problems each get their
  own dialog, with an "Open in system dialer" fallback. Half-typed codes are
  refused with an explanation instead of being dialled.
- **Call-screen redesign.** Samsung-style in-call screen: full-screen
  background photo under a dim/blur scrim (per-contact background from the
  contact page wins over the general one in Phone settings → Call screen;
  picked images are copied into app-private storage), status/avatar/name at
  the top, Record/Mute/Bluetooth + Speaker/Keypad/More grid, and a
  customisable end button (circle or pill, colour swatches or custom hex,
  size, optional label, phone-down or X icon) with a live preview in
  Settings. Grid buttons (Record/Bluetooth/More) can be hidden. Incoming
  calls can present full-screen, as a top popup (heads-up notification with
  Answer/Reject), or as a centred square card — while unlocked; the lock
  screen always gets the full screen. Swipe right to answer, left to reject.
  Change SIM mid-call ends the call and redials the same number on the other
  SIM (a live call cannot move between SIMs, and the UI says so first).
- **Mic-side call recording.** The Record button records the microphone only
  (`RECORD_AUDIO`, asked at that moment, after a disclosure dialog): Android
  does not let apps capture the other side of a call, so the recording may
  contain only your voice. A banner stays visible while recording, and the
  file is saved privately and noted on the call in Recents. Never secret.
- **Contacts, groups, blocking.** Full new-contact form (name parts, multiple
  phones/emails with types and custom labels, photo, company/job/address,
  birthday, website, note, favourite, groups, and which account to save to —
  the same account as your existing contacts by default, or device-only).
  Groups get photos (set/change/remove in Edit group), add-by-number, and
  group call/message that asks which member when there is more than one.
  Blocked numbers get a real management screen (from Recent, Phone settings
  → Call screen, or Recent settings): manual entry by number or SMS sender
  ID, the list with dates and per-number unblock, and unblock-all. One list
  drives call screening, SMS dropping, Recent hiding and dial refusal.
- **Languages.** The new screens (in-call, USSD/SIM selector, blocked,
  contact form, call-screen settings, screening settings, notification
  actions/channels) are translated in English, العربية and Deutsch — 428
  strings in each locale.

### 1.7.0 checklist (device test)

1. Install 1.7.0 (versionCode 8) over 1.6.0 — same signing key, data kept.
   Settings → About shows 1.7.0.
2. **USSD:** dial `*011#` (or your carrier's balance code) — the carrier
   reply shows in a dialog, no call is placed, nothing lands in Recents.
   Try a menu code and reply; try a half-typed code (`*011`) — it should
   explain, not dial. Deny the call permission once and check the dialog's
   "Open in system dialer" fallback.
3. **SIM selector** (dual SIM): tap to cycle Auto/SIM 1/SIM 2, long-press for
   the list; call and run a USSD code on each choice and confirm the line.
   Kill and reopen Lephono — the choice is remembered. Mid-call, More →
   Change SIM → confirm the end-and-redial lands on the other SIM.
4. **Backgrounds:** Phone settings → Call screen → set a general background,
   move Dim/Blur and watch the preview; call yourself and check the photo,
   scrim and readability. Set a different background on one contact's page
   and confirm that contact's calls use it and others use the general one.
   Remove both — the gradient returns.
5. **End button:** switch circle/pill, tap swatches, enter a custom hex
   (and a bad one — it should refuse), resize, toggle the label, switch
   phone-down/X; check the preview and a real call. Hide Record/Bluetooth/
   More and confirm the grid shrinks.
6. **Incoming styles:** pick Top popup, lock/unlock and call yourself —
   unlocked shows the heads-up with Answer/Reject, locked shows the full
   screen. Repeat with Square card (Answer hands over to the full in-call
   screen; Reject ends it; Back dismisses the card but keeps ringing) and
   Full screen. Swipe right/left on the full screen to answer/reject.
7. **Recording:** in a call tap Record → read the disclosure → grant the
   microphone permission; the red banner shows the timer and the
   "may capture only your voice" note. End the call and find the recording
   noted on it in Recents; play it back and confirm what was captured.
8. **Groups photo:** Contacts → a group → Edit group → set a photo, save,
   check it shows; change and remove it. Add a member by number; use group
   Call/Message with several members.
9. **Block:** Recent → Blocked numbers → add a number (and an SMS sender
   ID), call/text yourself from it (rejected/dropped/hidden as the roles
   allow), unblock it, then block two and Unblock all.
10. **New contact:** add a contact with two phones (different types, one
    custom label), an email, photo, company and a group; check it appears
    in the system Contacts app under the account you picked (and that
    "Device only" stays on the device). Switch the app language to العربية
    and Deutsch and spot-check the in-call, blocked and settings screens.

Known limits: USSD menu replies are a new single-shot request (some
carriers will not take them — the system-dialer fallback is there for that);
recording is microphone-side only and some phones block even that during
calls; blur below Android 12 is a soft low-resolution approximation; the
square/top incoming styles never replace the lock-screen full screen.
