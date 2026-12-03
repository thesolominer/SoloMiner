# SoloMiner

A free, open-source **solo Bitcoin miner for Android**. It mines real Bitcoin against a solo pool (default: [public-pool.io](https://web.public-pool.io)) to a Bitcoin address **you** enter.

> **It's a lottery.** The chance of a single phone finding a block is astronomically small, effectively zero. SoloMiner is a hobby and a free "lottery ticket," not a way to make money. Run it for fun; expect nothing.

---

## The one thing that matters for your safety

**SoloMiner only ever uses your _public_ wallet address.**

- It **never** asks for, stores, or transmits a private key or recovery (seed) phrase.
- Mining rewards, if one is ever found, are paid **directly to your address by the pool**. The app never holds or moves your funds.
- Even in the worst imaginable case, there is nothing in the app to steal: you only ever give it a public receive address.

If any app, website, or person ever asks for your private key or seed words "to mine", it is a scam. SoloMiner will never do this.

---

## Features

- Real Stratum solo mining with a native ARMv8 SHA-256 engine (single/double/triple-lane, auto-tuned per core)
- **Payout verification**: the app reads each block template and refuses to mine unless the reward goes to your address (configurable minimum share)
- Runs quietly in the background, survives reboot, stops itself when the device is hot, the battery is low, or in power-save mode
- Home-screen widget: live rate, 24-hour activity chart, last-hour rate chart, attempt counters
- Peak-rate record (compare phones), "closest to a block" record, and personal-best notifications in your language
- **19 languages**: English, Spanish, Portuguese, French, German, Italian, Polish, Turkish, Indonesian, Vietnamese, Russian, Ukrainian, Hebrew, Arabic, Persian, Hindi, Chinese, Japanese, Korean (auto-detects the phone's language, switchable in-app; the screen, widget and notifications all switch instantly; automatic RTL)
- No ads, **no trackers**, no analytics, no accounts

## Permissions, and why

| Permission | Why |
|---|---|
| `INTERNET` | Connect to the mining pool (Stratum) |
| `FOREGROUND_SERVICE` + `SPECIAL_USE` | Keep mining while the app is in the background |
| `WAKE_LOCK` | Keep the CPU awake while actively mining |
| `RECEIVE_BOOT_COMPLETED` | Resume mining after a reboot (if it was on) |
| `POST_NOTIFICATIONS` | Show the required background notice, and alert you **only** if a block is found |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Optional: let you allow uninterrupted background running |

No access to contacts, location, storage, camera, microphone, or any personal data.

## Install

Not available on Google Play (Google bans on-device mining apps). Install the APK directly:

1. Download `SoloMiner.apk` from the Releases page.
2. (Recommended) Verify the checksum (see **Verifying this build** below).
3. Open the APK and allow "install from unknown sources" if prompted.
4. On first launch, paste a **public** Bitcoin address to receive any reward.

## Build from source

No Gradle. You need a JDK, `clang` + `lld`, `aapt`, `dalvik-exchange` (dx), `zipalign`, `apksigner`, and an `android.jar` (API 33+):

```sh
git clone https://github.com/Thesolominer/SoloMiner.git
cd SoloMiner
ANDROID_JAR=/path/to/android.jar ./build.sh
```

The output is a signed `SoloMiner.apk`. The signing key is generated on first build if absent; keep your own key to publish consistent updates.

## Verifying this build (don't trust, verify)

For a crypto app, trust should come from verification, not reputation. Ways to check this one:

- **Read the source.** It's all here. The whole mining loop is in `src/app/solominer/`. Confirm for yourself that it only mines to the address you enter.
- **Checksum your download.** Each release lists the APK's SHA-256. Verify it matches:
  ```sh
  sha256sum SoloMiner-3.9.4.apk
  ```
  Current release (`v3.9.4`): `575bed1cc04cd4efab7337aedbb8f00f96d9f3c420c5596bd313264a7d93726d`
- **VirusTotal**: about 70 engines plus static analysis. Verify *this* build (the link resolves to the file with the SHA-256 above; if no report exists yet, upload the APK there and it will):
  [VirusTotal report ↗](https://www.virustotal.com/gui/file/575bed1cc04cd4efab7337aedbb8f00f96d9f3c420c5596bd313264a7d93726d)
  This build: **0/65** detections. (Some engines *may* label mining software as `Riskware`/`Miner`/`CoinMiner`. That's a *category* label, not a sign of malware.)
- **Exodus Privacy**: their online reports only cover apps on Google Play or F-Droid, so there's no SoloMiner report there yet. You can scan the APK yourself with their local tool, [exodus-standalone](https://github.com/Exodus-Privacy/exodus-standalone):
  ```sh
  docker run -v $(pwd)/SoloMiner-3.9.4.apk:/app.apk --rm -i exodusprivacy/exodus-standalone
  ```
  SoloMiner has **zero trackers** and **no third-party libraries at all**: every class in the APK is SoloMiner's own code (`app.solominer.*`).
- **MobSF**: the open-source [Mobile Security Framework](https://github.com/MobSF/Mobile-Security-Framework-MobSF) produces a full static-analysis report of the APK; run it yourself.

## Support the project 🧡

SoloMiner is free and open source. If it brought you a smile (or a block!), a Bitcoin tip is appreciated, never required.

```
bc1q33mvewvut6ndnmc8qw8c7y58rntwlfth35pvk4
```

## Responsible use

SoloMiner is built to be transparent: it only ever mines in the open: a visible notification, live stats, and a public address **you** entered. It never mines silently or without consent. Please keep it that way. Don't repackage it to mine on devices without their owner's clear, informed agreement, to hide that mining is happening, or to disguise it as another app. Mining on hardware you don't own or control, without permission, is abuse. And no amount of it meaningfully threatens the Bitcoin network anyway. This is a hobby lottery; run it on your own phone, for fun.

## Disclaimer

Educational / hobby software. Solo mining has a near-zero probability of reward; do not expect income, and only mine with hardware and electricity you're happy to spend for fun. Nothing here is financial advice.

## License

[MIT](LICENSE) © Thesolominer. Use it, modify it, share it. Just keep the copyright notice.
