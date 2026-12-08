# iLauncher — Liquid Glass Edition

An Android home-screen replacement for Xiaomi HyperOS, inspired by the iOS 26 Liquid Glass visual language. The project aims to make a supported Xiaomi phone feel much closer to an iPhone while keeping Android and HyperOS underneath.

## Current launcher foundation

- Android HOME + DEFAULT intent registration and normal app-launcher entry point.
- Installed-app discovery through PackageManager launcher activities.
- Tap-to-launch installed Android apps.
- Four-column home grid with horizontal paging.
- Four-icon translucent dock, prioritising Phone, Messages, Browser and Camera where available.
- Swipe-up App Library with search.
- iOS-inspired date and clock widgets.
- Pastel Liquid Glass-inspired wallpaper palettes and translucent surfaces.
- Control Centre-style overlay with shortcuts into the corresponding HyperOS settings pages.
- Launcher settings for wallpaper selection and app labels.
- Refreshes the installed-app list when returning to the launcher.
- GitHub Actions debug APK build.

## Important scope distinction

The APK is the launcher layer. Android does not let an ordinary third-party launcher replace every protected system surface.

The project is being developed as two coordinated deliverables:

1. **iLauncher APK** — home screen, app grid, dock, App Library, widgets, gestures and launcher-level Control Centre presentation.
2. **HyperOS MTZ theme package** — native Xiaomi theme resources for supported lock-screen, icon, System UI, status-bar, messaging and other themeable surfaces.

The MTZ package must be built and tested against the exact Xiaomi device, ROM region, HyperOS build and Themes app version. A launcher APK alone cannot replace the secure lock screen, protected notification shade or system boot sequence.

## Target device

Initial compatibility target: Xiaomi 15T Global (MIXM). The launcher is a standard Android HOME app and should remain usable on other compatible Android devices. Native MTZ resources will be tested separately against the target HyperOS build.

## Verified development target

The initial physical-device target supplied for the project is:

- Device: Xiaomi 15T
- ROM: Global (MIXM)
- HyperOS: `3.0.304.0.WOEMIXM` (C11)
- Android: 16
- Android security update: 2026-10-01
- Xiaomi Themes app: `3.0.5.16-global`

The Themes app version is not listed in the current independently maintained MTZ Studio compatibility matrix, so local MTZ import is treated as **unverified** until the native import surface is checked on this exact device. Do not assume compatibility merely from the numeric version or Global suffix.

## Build

Open the project in Android Studio or use **Actions → Android debug APK** and download the `ilauncher-debug-apk` artifact.

## Set as default on Xiaomi

Install the APK, then open Settings → Apps → Manage apps → Default apps → Launcher (wording varies by HyperOS version) and choose **iLauncher**. You can also press Home after installation and choose iLauncher in Android's Home-app chooser when offered.

## Current limitations and next work

- The Liquid Glass treatment is currently launcher-level styling; native system blur and adaptive material effects vary by Android/HyperOS support.
- Drag-to-rearrange icons, user-created folders, true Android widgets, custom icon-pack mapping and dedicated wallpaper import are not implemented yet.
- The Control Centre opens real HyperOS settings pages for protected toggles; it does not silently change restricted Wi-Fi, Bluetooth or Airplane Mode state.
- The standalone MTZ theme package, native lock-screen resources, System UI assets, message-app skin, and boot animation are the next product layer and require on-device compatibility testing.
