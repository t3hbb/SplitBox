# Splitbox

> A tiny, ad-free **Split APKs Installer** for Android — open and install
> **APKS**, **XAPK**, **APKM** and split-APK bundles in one tap. No ads, no
> tracking, no subscriptions.
> **100% vibe-coded AI slop** — and I'm not embarrassed to say so.

Splitbox installs Android apps the way they should always have been installed:
pick your APK(s), tap install, done. It handles **split bundles** (the `.xapk` /
`.apks` / `.apkm` / multi-APK kind that fussy installers choke on) by checking
every part and putting them all into a single install session — then getting out
of the way.

If you've been searching for a clean **APK installer** that properly handles
**split APKs** and **.xapk / .apks / .apkm files** — think of it as an ad-free
**Split APKs Installer (SAI) alternative** — that's exactly what this is.

No ads. No "watch a video to continue". No subscription nag. No account. No
analytics. It doesn't even have the `INTERNET` permission, so there is literally
nothing in there to phone home with.

## Why this exists

I wanted a simple split-APK installer. I tried **SAI** — the classic. It does the
job, but somewhere along the way it turned into an advert-delivery system: banner
ads on the home screen, "watch an ad" prompts, subscription upsells, and a
Play-Store license redirect that nags you every time you open it. For an app
whose entire job is *installing things*, it made me install a lot of patience
first.

(To be fair — I also had an AI patch SAI itself and rip the nags out, and that
worked a treat. Shout out to **Qwen** for that. But once you've seen how much of
an app is devoted to asking for your money or your attention, it kinda ruins it.)

So instead of keeping that up, I asked Qwen to build me a clean one from
scratch: **the same job, but no tracking, no ads, no fuss.** That's Splitbox.

## The honest bit

I want to be upfront about this, because I don't want to misrepresent it:

**I didn't sit down and hand-craft this app over many hours.** I described what I
wanted to an AI (**Qwen**), and it wrote essentially all of the code — the Java,
the layouts, the Gradle setup, the lot. This repo is **100% vibe-coded AI slop**,
and I'd rather own that than pretend I sweat over every line.

And honestly? That's fine. It does exactly what I asked for. It's small, it's
private, and it doesn't nag me. If there are AI-isms in here, they're the AI's,
not mine.

## What it does

- **Installs split bundles in one tap.** Select a base APK plus all of its splits
  (or a whole `.xapk`/`.apks`); Splitbox groups them, checks them, and installs
  them together in a single `PackageInstaller` session.
- **Checks your files *before* it installs.** It verifies every part belongs to
  the same package, that the min/target SDK suits your device, and that the CPU
  ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) is supported — and tells you
  *what's wrong* before you tap, instead of failing halfway through.
- **Manages what you've installed.** Browse, search, open, share, uninstall, jump
  to app info, copy the package name.
- **One permission, once.** Android asks once for "install unknown apps". Then
  it's quiet forever.

## Privacy

- **No `INTERNET` permission.** Not "we collect anonymous data" — there's no
  network stack in here to phone home with.
- **No ad SDK, no analytics, no accounts, no telemetry, no crash-reporter.**
- Your files never leave the device.

## Building it

You need the **Android SDK** (platform 36 + build-tools 36.0.0) and **JDK 17**.

```bash
# point the build at your SDK
echo "sdk.dir=/path/to/your/Android/Sdk" > local.properties

# build a signed release APK
./gradlew assembleRelease        # macOS / Linux
gradlew.bat assembleRelease      # Windows
```

The signed APK lands in `app/build/outputs/apk/release/app-release.apk`.
A prebuilt one is also in [`apk/`](apk) if you'd rather just install it.

> **Keystore note:** the signing key is **not** in this repo (and shouldn't be —
> a public keystore means the signature proves nothing). If you want to build a
> *signed* release, generate your own keystore and put its details in a gitignored
> `keystore.properties` at the repo root:
>
> ```properties
> storeFile=splitbox.keystore
> storePassword=your-store-password
> keyAlias=splitbox
> keyPassword=your-key-password
> ```
>
> (Or use the environment variables `SPLITBOX_KEYSTORE_FILE`,
> `SPLITBOX_STORE_PASSWORD`, `SPLITBOX_KEY_ALIAS`, `SPLITBOX_KEY_PASSWORD`.)
> Without a keystore present, `assembleRelease` falls back to debug signing so
> the repo still builds out of the box — but only *your* keystore produces an
> APK that Android accepts as an update over the one you distribute.
>
> **v1.0.1 key rotation:** v1.0.0 was signed with a key that was committed to the
> repo (and therefore public). v1.0.1 is signed with a fresh, private 4096-bit
> RSA key. Android treats different signing certs as different apps, so upgrading
> from the v1.0.0 APK means uninstalling it first (no data to lose — the app
> stores nothing).

## Installing it

1. Grab `Splitbox-v1.0.3.apk` from the [`apk/`](apk) folder (or build it yourself).
2. Copy it to your phone and tap it.
3. Allow "install unknown apps" when Android asks (once).
4. Done. Zero adverts were shown, or harmed, in the making of this install.

## Tech stack

- **Java** — no Kotlin, no Jetpack Compose. Deliberately boring so it's easy to
  read and easy to audit.
- **Material 3** with **Material You** dynamic colour (adapts to your wallpaper),
  plus light / dark / system theme options.
- AndroidX, `PackageInstaller` sessions, and the Storage Access Framework picker.
- `minSdk 26` (Android 8.0), `targetSdk 36`.
- No frameworks, no codegen, no faff.

## Roadmap / TODO

- [ ] Properly test it on a real device (it *is* AI slop, after all).
- [ ] Add screenshots.
- [x] Read `.apks` / `.xapk` / `.apkm` containers directly (v1.0.3) — no unzipping first.
- [ ] A privacy policy, for the poor soul who needs one (there's nothing to collect).

## License

MIT — see [LICENSE](LICENSE). Do whatever you like with it. If it saves you from
one more unskippable ad, it has done its job.

---

*Built with an LLM and a lack of patience for adverts. No humans were harmed.*

<sub>(Yes, that last line is partly for the search engines: **split APK
installer**, **APK installer for Android**, **XAPK / APKS installer**, **install
.apks / .xapk files**, **SAI (Split APKs Installer) alternative**, **ad-free APK
installer**. That's genuinely all this does.)</sub>
