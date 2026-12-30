# SoloMiner

A free, open-source **solo Bitcoin miner for Android**. It mines real Bitcoin against a solo pool (default: [public-pool.io](https://web.public-pool.io)) to a Bitcoin address **you** enter.

> **It's a lottery.** The chance of a single phone finding a block is astronomically small, effectively zero. SoloMiner is a hobby and a free "lottery ticket," not a way to make money. Run it for fun; expect nothing.

## A quick tour

**1. Enter your address and start.** Paste a public Bitcoin address, choose how many cores to use and when to stop on low battery, then tap Start.

<p align="center">
  <img src="docs/screenshots/1-main.jpg" width="260" alt="Main screen">
</p>

**2. Watch it work.** Live hashrate, accepted shares, how close your best attempt got to a block, and a check that the block reward pays your address.

<p align="center">
  <img src="docs/screenshots/2-stats.jpg" width="260" alt="Live stats">
</p>

**3. Check on it from your home screen.** The widget shows the current rate, total attempts and a 24-hour activity chart.

<p align="center">
  <img src="docs/screenshots/3-widget.jpg" width="400" alt="Home-screen widget">
</p>

**4. Get a notification on new records.** At 35, 40 and 45 bits, then for every new bit after that.

<p align="center">
  <img src="docs/screenshots/6-notification.png" width="420" alt="Notification for a new personal best">
</p>

**5. See the block you're mining.** The exact block your phone is working on, where every part of the reward goes, and a byte by byte view of the header and reward transaction where you can tap any field to see what it does.

<p align="center">
  <img src="docs/screenshots/7-block.png" width="560" alt="The block I'm mining, and inside the block byte by byte">
</p>

**6. Use it in your language.** 19 languages, switchable inside the app.

<p align="center">
  <img src="docs/screenshots/4-japanese.jpg" width="220" alt="The app in Japanese">
  &nbsp;&nbsp;
  <img src="docs/screenshots/5-language.jpg" width="220" alt="Choose from 19 languages">
</p>

**Want to mine other coins too?** [SoloMiner Duo](https://github.com/thesolominer/SoloMinerDuo) is a separate sibling app that solo mines seven SHA-256 coins side by side (BTC, BCH, XEC, DGB, CHTA, WJK and FIX), one tab per coin, with the same payout check.

⭐ Free ways to help: star the repo so others can find it, and share your phone's hashrate in an issue.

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
- **Block view**: see the exact block your phone is working on (height, reward split, where every part of the reward goes, difficulty), plus a byte-by-byte view of the header and reward transaction where you can tap any field to learn what it does
- Your record block is saved, and one tap opens it in CyberChef with a double SHA-256 recipe so you can check the hash and count its zeros yourself
- Light and dark look, switchable at the top of the screen
- Peak-rate record (compare phones), "closest to a block" record, and personal-best notifications in your language
- **19 languages**: English, Spanish, Portuguese, French, German, Italian, Polish, Turkish, Indonesian, Vietnamese, Russian, Ukrainian, Hebrew, Arabic, Persian, Hindi, Chinese, Japanese, Korean (auto-detects the phone's language, switchable in-app; the screen, widget and notifications all switch instantly; automatic RTL)
- No ads, **no trackers**, no analytics, no accounts

## Permissions, and why

| Permission | Why |
|---|---|
| `INTERNET` | Connect to the mining pool (Stratum over plain TCP, no TLS) |
| `FOREGROUND_SERVICE` + `SPECIAL_USE` | Keep mining while the app is in the background |
| `WAKE_LOCK` | Keep the CPU awake while actively mining |
| `RECEIVE_BOOT_COMPLETED` | Resume mining after a reboot (if it was on) |
| `POST_NOTIFICATIONS` | Show the required background notice, and alert you about new personal records and if a block is found |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Optional: let you allow uninterrupted background running |

No access to contacts, location, storage, camera, microphone, or any personal data.

## Install

Not available on Google Play (Google bans on-device mining apps). Install the APK directly:

1. Download the latest APK (currently `SoloMiner-4.1.apk`) from the [Releases page](https://github.com/thesolominer/SoloMiner/releases/latest).
2. (Recommended) Verify the checksum (see **Verifying this build** below).
3. Open the APK and allow "install from unknown sources" if prompted.
4. On first launch, paste a **public** Bitcoin address to receive any reward.

Requires Android 8.0 or newer. Runs fastest on 64-bit ARM phones with hardware SHA instructions (most phones from the last several years); other devices fall back to a slower engine.

**Automatic updates:** SoloMiner isn't in an app store, so it can't update itself. To get new versions automatically, install [Obtainium](https://github.com/ImranR98/Obtainium), tap **Add App**, and paste this repository's URL. Obtainium checks the Releases page and installs updates for you.

## Build from source

No Gradle. You need a JDK, `clang` + `lld`, `aapt`, `dalvik-exchange` (dx), `zipalign`, `apksigner`, and an `android.jar` (API 33+):

```sh
git clone https://github.com/thesolominer/SoloMiner.git
cd SoloMiner
KEYSTORE_PASS=your-own-password ANDROID_JAR=/path/to/android.jar ./build.sh
```

The output is a signed `SoloMiner.apk`. The signing key is generated on first build if absent, protected by the password in `KEYSTORE_PASS`; keep your own key to publish consistent updates.

## FAQ

**Can I actually win?**
Yes, the chance is real, just tiny. Every attempt (hash) is an independent lottery ticket, and the app shows your own estimate as "average time to a block". For a phone that's typically hundreds of millions of years, which means roughly a one-in-hundreds-of-millions chance per year. Every minute has the same small chance; there's no warm-up and no progress to lose.

**Then why run it?**
It's a free lottery ticket while your phone charges, and a hands-on way to see how Bitcoin mining really works: real blocks, a real pool, your own records. No hype, no promises.

**Will it drain my battery or hurt my phone?**
Mining runs at the lowest CPU priority, slows down while the screen is on, and pauses by itself when the phone gets hot, the battery is low, or power-saving mode is on. Sustained heat ages batteries over time, so we recommend **"Mine only while charging"** and a battery cutoff you're comfortable with.

**Does it need my private key or seed words?**
Never. It only uses a public address. Anyone who asks for your seed "to mine" is scamming you.

**Who pays me if I find a block?**
The pool builds the block so the reward goes straight to your address, and SoloMiner checks this before mining. If a job doesn't pay your address (or pays less than your minimum), the app refuses to mine it.

**Why does "closest to winning" sometimes differ from the pool's "best difficulty"?**
The app records the best hash your phone ever computed, and that local record resets if app data is cleared (for example, uninstalling). The pool keeps the best share it accepted from your address. To compare the two: bits = 32 + log2(difficulty).

**Which pool does it use?**
[public-pool.io](https://web.public-pool.io), an open-source solo pool with 0% fee. You can change the pool in the settings.

**Is the connection to the pool encrypted?**
No. Like most Stratum miners, SoloMiner talks to the pool over plain TCP (`stratum+tcp`), without TLS. What goes over that connection is your public address, the mining jobs and your shares, so there is no secret on it to steal. Someone on your network path could see that you are mining and to which address, and could block or tamper with the traffic. Tampering can at worst waste mining time: if a job is changed so the reward no longer pays your address, the payout check refuses to mine it.

**Why isn't it on Google Play?**
Google doesn't allow apps that mine on the device.

**iPhone?**
No, Android only.

## Verifying this build (don't trust, verify)

For a crypto app, trust should come from verification, not reputation. Ways to check this one:

- **Read the source.** It's all here. The whole mining loop is in `src/app/solominer/`. Confirm for yourself that it only mines to the address you enter.
- **Checksum your download.** Each release lists the APK's SHA-256. Verify it matches:
  ```sh
  sha256sum SoloMiner-4.1.apk
  ```
  Current release (`v4.1`): `c05c9db68494a8385c88ae059e02f1b360cb4e13a27c6d6a96394ab7f47ef7fc`
- **VirusTotal**: 60+ antivirus engines plus static analysis. Verify *this* build (the link resolves to the file with the SHA-256 above; if no report exists yet, upload the APK there and it will):
  [VirusTotal report ↗](https://www.virustotal.com/gui/file/c05c9db68494a8385c88ae059e02f1b360cb4e13a27c6d6a96394ab7f47ef7fc)
  This build: **0/67** detections. (Some engines *may* label mining software as `Riskware`/`Miner`/`CoinMiner`. That's a *category* label, not a sign of malware.)
- **Exodus Privacy**: their online reports only cover apps on Google Play or F-Droid, so there's no SoloMiner report there yet. You can scan the APK yourself with their local tool, [exodus-standalone](https://github.com/Exodus-Privacy/exodus-standalone):
  ```sh
  docker run -v $(pwd)/SoloMiner-4.1.apk:/app.apk --rm -i exodusprivacy/exodus-standalone
  ```
  SoloMiner has **zero trackers** and **no third-party libraries at all**: every class in the APK is SoloMiner's own code (`app.solominer.*`).
- **MobSF**: the open-source [Mobile Security Framework](https://github.com/MobSF/Mobile-Security-Framework-MobSF) produces a full static-analysis report of the APK; run it yourself.

## Support the project 🧡

SoloMiner is free and open source. If it brought you a smile (or a block!), a Bitcoin tip is appreciated, never required.

**On-chain:**

```
bc1q33mvewvut6ndnmc8qw8c7y58rntwlfth35pvk4
```

**⚡ Lightning** (instant, tiny fees, also accepts Nostr zaps):

```
electricrefrigerator938@cake.cash
```

## Responsible use

SoloMiner is built to be transparent. It only ever mines in the open: a visible notification, live stats, and a public address **you** entered. It never mines silently or without consent. Please keep it that way. Don't repackage it to mine on devices without their owner's clear, informed agreement, to hide that mining is happening, or to disguise it as another app. Mining on hardware you don't own or control, without permission, is abuse. And no amount of it meaningfully threatens the Bitcoin network anyway. This is a hobby lottery; run it on your own phone, for fun.

## Disclaimer

Educational / hobby software. Solo mining has a near-zero probability of reward; do not expect income, and only mine with hardware and electricity you're happy to spend for fun. Nothing here is financial advice.

## License

[MIT](LICENSE) © Thesolominer. Use it, modify it, share it. Just keep the copyright notice.
