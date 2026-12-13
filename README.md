# Kira Avatar Overlay

A modular Android screen-overlay companion app featuring **Kira**, a photorealistic dog avatar rendered on top of any screen using `WindowManager`, `ForegroundService`, and Jetpack Compose.

The architecture separates domain state, physics, environment observation, window management, and rendering behind strict module boundaries so the 2D WebP renderer can be swapped for a 3D renderer without changing behavioral or overlay logic.

---

## Features

- **Manifest-Driven 2D WebP Rendering (`rendering:photoreal2d`)**
  - Plays `380 × 380` RGBA WebP frame sequences defined in [`app/src/main/assets/kira/manifest.json`](app/src/main/assets/kira/manifest.json) with `BOTTOM_CENTER` anchoring and per-action facing/mirroring (`FrameAlignment`).
  - Supports per-action frame rates and `LOOP` / `ONCE` playback modes, emitting `RenderEvent.AnimationFinished` back to the domain engine.
  - Uses target-size decoding (`AndroidAssetFrameDecoder`) and a 2-action cache (`TwoActionFrameCache`) to keep decoded bitmap memory bounded.

- **Autonomous & Interactive Behavioral Engine (`domain:behavior`)**
  - Strategy-based state machine (`DefaultAvatarBehaviorEngine` & `KiraBehaviorStrategies`) operating on normalized screen coordinates (`0.0f..1.0f`).
  - **Autonomous cycles:** weighted random `idle` and `walk` behaviors, plus rest transitions (`lie_down` → `sleep` → `get_up` → `idle`).
  - **User interactions:**
    - `Single Tap`: plays `tap_reaction` → `idle` (or wakes Kira from `sleep` via `get_up`).
    - `Double Tap`: plays `roll_over` → `get_up` → `idle`.
    - `Drag`: switches to `dragged` with smooth raw touch tracking (`RawTouchTrackingLayout`).
  - **Safety & power:** safety timeouts for `OnAnimationEnd` states and automatic loop suspension when the screen is off.

- **Touch Pass-Through Overlay & Edge-Dismiss (`overlay`)**
  - Hosted in a `ForegroundService` (`KiraOverlayService`, `foregroundServiceType="specialUse"`) with an explicit Compose lifecycle bridge (`OverlayLifecycleOwner`).
  - Uses `WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY` with `FLAG_NOT_FOCUSABLE` and `FLAG_LAYOUT_NO_LIMITS`, dynamically sized to Kira's footprint so touches outside the avatar pass through to underlying apps.
  - Dragging Kira past the left or right screen-edge threshold transitions to `edge_hide`, hiding her off-screen and suspending rendering until recalled from the app or persistent notification.

- **Context-Awareness & IME Adaptation (`domain:environment`, `app`)**
  - `AndroidEnvironmentContextProvider` observes screen state, charging state, time of day, and soft keyboard (IME) visibility.
  - Adapts safe vertical bounds when the keyboard appears and restores Kira's pre-IME position once dismissed.
  - Main app (`MainActivity` / `MainViewModel`) provides overlay & notification permission onboarding, service controls, and DataStore-persisted settings for avatar size (`widthFraction`), walk speed multiplier, and context-awareness.

---

## Tech Stack

- **Language & Build:** Kotlin `2.1.20`, Android Gradle Plugin `8.7.3`, Gradle Kotlin DSL, Java `21`
- **Android SDK:** Min SDK `26` (Android 8.0) / Compile & Target SDK `35` (Android 15)
- **UI & Overlay:** Jetpack Compose (BOM `2025.02.00`), Material 3, Android `WindowManager`, `ForegroundService`
- **Async & DI:** Kotlin Coroutines & Flow (`1.9.0`), Hilt (`2.54`) with KSP
- **Serialization & Persistence:** `kotlinx.serialization` (`1.7.3`), AndroidX DataStore Preferences (`1.1.2`)
- **Testing:** JUnit 4, Truth, Turbine, `kotlinx-coroutines-test`

---

## Module Architecture

```text
KiraAvatarOverlay
├── app/                     # Entry point, Hilt DI modules, onboarding & settings UI, DataStore, Kira assets
├── core/
│   ├── model/               # Pure domain models (AvatarState, AvatarInteraction, ScreenBounds, RenderEvent)
│   └── common/              # Normalized math utilities and runtime abstractions (clock, dispatchers)
├── domain/
│   ├── environment/         # EnvironmentSnapshot & EnvironmentContextProvider contract
│   └── behavior/            # AvatarBehaviorEngine, DogBehaviorStrategy, CompletionPolicy, KiraBehaviorStrategies
├── rendering/
│   ├── api/                 # AvatarRenderer Compose contract
│   ├── photoreal2d/         # Manifest parser, target-size WebP decoder, 2-action cache, PhotoReal2DRenderer
│   └── realistic3d/         # Stub module prepared for future 3D AvatarRenderer implementation
└── overlay/                 # KiraOverlayService, OverlayLifecycleOwner, OverlayWindowController, RawTouchTrackingLayout
```

---

## Asset & Behavior Catalog

| Action | Frames | FPS | Playback | Next |
| :--- | :---: | :---: | :---: | :--- |
| `idle` | 34 | 12 | `LOOP` | — |
| `walk` | 13 | 24 | `LOOP` | — |
| `tap_reaction` | 24 | 12 | `ONCE` | `idle` |
| `roll_over` | 28 | 12 | `ONCE` | `get_up` |
| `lie_down` | 61 | 12 | `ONCE` | `sleep` |
| `sleep` | 24 | 12 | `LOOP` | — |
| `get_up` | 10 | 12 | `ONCE` | `idle` |

Engine-only states: `dragged` (renders `idle`) and `edge_hide` (renders `walk`).

---

## Getting Started

### Prerequisites

- Android Studio (supporting AGP `8.7.3` and JDK 21)
- Android device or emulator running **Android 8.0 (API 26)** or higher

### Build & Test

Run unit tests across all modules:

```bash
./gradlew test
```

Build the debug APK:

```bash
./gradlew assembleDebug
```

When launching the app on a device, grant the **Display over other apps** (`SYSTEM_ALERT_WINDOW`) permission (and notification permission on Android 13+) when prompted, then start the overlay service.

---

## Specifications

For detailed architectural diagrams, transition rules, and asset provenance, see [`dog_avatar_overlay_specs_en.md`](dog_avatar_overlay_specs_en.md).

---

## License

This project uses two licenses:

- **Source code** — MIT License, see [`LICENSE`](LICENSE). This covers all code, build files, documentation, and `app/src/main/assets/kira/manifest.json`.
- **Kira assets** — All rights reserved, see [`LICENSE-ASSETS`](LICENSE-ASSETS). This covers the dog's image frames (`app/src/main/assets/kira/**/*.webp`), the source footage they come from, and Kira's likeness. They are **not** MIT-licensed.

To reuse the code with another character, replace the frames in `app/src/main/assets/kira/` with your own and update `manifest.json`.
