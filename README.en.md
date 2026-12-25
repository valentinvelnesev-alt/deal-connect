<div align="center">

<img src="docs/images/banner-en.webp" alt="Deal Connect — VPN for Android and Windows" width="100%">

The app for [Deal VPN](https://dealands.com) subscriptions: one link, one button, all the code in the open.

[![Android](https://img.shields.io/badge/Android-1.2-1f5fff?style=flat-square&logo=android&logoColor=white)](https://github.com/valentinvelnesev-alt/deal-connect/releases/tag/android-v1.2)
[![Windows](https://img.shields.io/badge/Windows-0.2.0-1f5fff?style=flat-square)](https://github.com/valentinvelnesev-alt/deal-connect/releases/tag/windows-v0.2.0)
[![Build](https://img.shields.io/github/actions/workflow/status/valentinvelnesev-alt/deal-connect/build.yml?branch=main&style=flat-square&label=build)](https://github.com/valentinvelnesev-alt/deal-connect/actions/workflows/build.yml)
[![Telegram](https://img.shields.io/badge/Telegram-news-1f5fff?style=flat-square&logo=telegram&logoColor=white)](https://t.me/dealvpnews)

[Русский](README.md) · **English**

</div>

## Download

| System | File | Requires |
|---|---|---|
| **Android** | [**Deal-Connect.apk**](https://github.com/valentinvelnesev-alt/deal-connect/releases/download/latest/Deal-Connect.apk) · 29 MB | Android 6 or newer |
| **Windows** | [**DealConnect-setup.exe**](https://github.com/valentinvelnesev-alt/deal-connect/releases/download/latest/DealConnect-setup.exe) · 70 MB | Windows 10 (1809 or newer) or 11, 64-bit, not ARM |

These links always point to the latest version. Older versions and notes are in [Releases](https://github.com/valentinvelnesev-alt/deal-connect/releases).

> [!IMPORTANT]
> Download Deal Connect only from here or from [dealands.com](https://dealands.com).

## Connect

1. Get your subscription link from the [bot](https://t.me/dealvpnbot) or your [account](https://lk.dealands.com).
2. Paste it into the app. On a phone you can scan the QR code instead.
3. Press Connect.

The Windows installer has no paid code signature, so Windows may show “Windows protected your PC” and “Unknown publisher”. Choose **More info**, then **Run anyway**. You can [check the file](#check-the-file) first.

## Screens

<img src="docs/images/android.webp" alt="Android: home, servers, subscription and statistics" width="100%">

<br>

<img src="docs/images/windows.webp" alt="Windows: home and settings" width="100%">

## Features

| | Android | Windows |
|---|:---:|:---:|
| All device traffic through the VPN | ✅ | ✅ |
| Automatic server choice and ping | ✅ | ✅ |
| “Russia without VPN” profile: Russian sites open directly | ✅ | ✅ |
| Ad address blocking | ✅ | ✅ |
| Custom routing profiles | ✅ | ✅ |
| Subscription term, traffic and device list | ✅ | ✅ |
| Statistics and speed | ✅ | ✅ |
| Light and dark theme, Russian and English | ✅ | ✅ |
| VPN for chosen apps only | ✅ | — |
| Subscription by QR code | ✅ | — |
| Reminder before the subscription ends | ✅ | — |
| Start with the system, icon near the clock | — | ✅ |
| Fallback connection method | — | ✅ |

**Protocols:** `VLESS` `Reality` `VMess` `Trojan` `Shadowsocks` `Hysteria2`

**Transports:** `TCP` `XHTTP` `WebSocket` `gRPC` `HTTPUpgrade`

## Why you can trust it

- **Open code.** The source of both apps is in [`android`](android) and [`windows`](windows). Read it or build it yourself.
- **Official cores.** The scripts download them from their authors and verify checksums: [Android](android/scripts/fetch-core.sh), [Windows](windows/scripts/fetch-core.sh).
- **Public builds.** GitHub [runs the tests and builds both apps](https://github.com/valentinvelnesev-alt/deal-connect/actions/workflows/build.yml) from this code.
- **No ads, no analytics.** Neither app includes an advertising or tracking library.

### Check the file

Every release has a `SHA256SUMS` file. Compare it with the checksum of your download:

```powershell
Get-FileHash .\DealConnect-setup.exe
```

```bash
sha256sum Deal-Connect.apk
```

## What is sent over the network

| Where | What | Why |
|---|---|---|
| Deal VPN subscription server | Subscription link, device ID and model, system version | Get the servers and count devices |
| `lk.dealands.com` | Subscription key and device ID | Show and remove devices |
| `dealands.com` | A plain file request | Check for a new version |
| `gstatic.com`, `cloudflare.com` | An empty request | Check the connection and ping |

Statistics and the log stay on the device. Site addresses are not logged unless you turn that on. See the [privacy policy](https://telegra.ph/Politika-konfidencialnosti-11-04-92) (in Russian).

## Build it yourself

- [Android](android/README.md): Kotlin and Compose, Xray core
- [Windows](windows/README.md): C# and Avalonia, Xray and sing-box cores

## Report a problem

Open an [issue](https://github.com/valentinvelnesev-alt/deal-connect/issues/new/choose) or write to [support](https://t.me/dealsupbot). Never post your subscription link: anyone can connect with it. For vulnerabilities see [SECURITY.md](SECURITY.md).

## Rights

The name, logo and astronaut belong to Deal VPN. Third-party software and licences are listed in [THIRD_PARTY.md](THIRD_PARTY.md).
