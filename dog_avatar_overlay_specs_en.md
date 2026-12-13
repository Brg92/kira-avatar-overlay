# Project Specifications: Realistic Dog Screen Avatar — Kira (Android / Jetpack Compose)

* **Document Version:** 1.3 (Asset Manifest, Extended Behavior Catalog & One-Shot Transitions)
* **Target Platform:** Native Android (Min SDK 26 / Android 8.0+ — Target SDK 35 / Android 15)
* **Tech Stack:** Kotlin, Jetpack Compose, Coroutines & Flow, Hilt (Dependency Injection), kotlinx.serialization, Android `WindowManager` & `ForegroundService`
* **Product Purpose:** Personal entertainment via a photorealistic overlay ("on top") avatar of the user's own dog (**Kira**), already digitized, living and moving across the smartphone screen. The architecture is modular and strictly decoupled to support future evolutions (switching from 2D photorealistic assets to a realistic 3D model, adding new behaviors, context awareness, and interaction with open apps).

### Changelog

| Version | Changes |
| :--- | :--- |
| 1.3 | Added `manifest.json` asset contract (per-action `fps`, `playback`, `next`). Added behaviors `lie_down`, `get_up`, `roll_over`. Double Tap now maps to `roll_over`. Added `RenderEvent` callback so one-shot animations can complete without the engine knowing frame data. Added `CompletionPolicy` to `DogBehaviorStrategy`. Added renderer memory budget and frame-decoding rules. |
| 1.2 | Asset contract & MVP architecture alignment. |

---

## 1. Core Objectives & Requirements

### 1.1 Functional Requirements (MVP - Phase 1)
1. **2D Photorealistic Rendering with Transparency:** Display pre-digitized frame sequences of Kira (`.webp` format with alpha channel, bottom-center anchored) on top of any OS screen.
2. **Proportions & Ergonomics:** Dynamic sizing proportional to the smartphone screen width (recommended default: `16% – 20%` of screen width), anchored at the base of the paws (*bottom-center anchor*), configurable by the user so it does not obstruct the keyboard or navigation buttons.
3. **Autonomous & Extensible Behavioral Engine:**
   * Weighted random autonomous behaviors.
   * Immediate reaction to direct user interaction (`Single Tap`, `Double Tap`, `Drag`).
   * One-shot transition animations (`lie_down`, `get_up`, `tap_reaction`, `roll_over`) that chain automatically into the next behavior.
   * Modular strategy-based design to register new behaviors without modifying the core engine.
4. **Edge-Dismiss / Screen-Edge Hiding ("Do Not Disturb" Mode):**
   * Dragging Kira toward the outer lateral edges (left or right) beyond a defined threshold causes the avatar to **slide out of view**, leaving the screen unobstructed while offering quick ways to recall her when desired.
5. **Touch Pass-Through:** The overlay intercepts touch events **exclusively** within the avatar's bounding box; the rest of the screen remains completely interactive for underlying system or third-party apps.

### 1.2 Non-Functional Requirements & Future-Proofing
1. **Seamless 2D → 3D Switch:** Movement logic, states, and input handling are completely agnostic to the rendering technology. Replacing the 2D photorealistic renderer with a 3D model will only require a new implementation of the `AvatarRenderer` contract.
2. **Context-Awareness Readiness (App/System Interaction):** In Phase 1, the avatar does not interact with open apps, but the architecture includes an event-observation layer (`EnvironmentContextProvider`) ready to ingest future signals such as foreground app category, keyboard (IME) visibility, battery level, time of day, notifications, or device sensors.
3. **Power Efficiency:** Automatic suspension of animation and rendering loops when the screen is off (`ACTION_SCREEN_OFF`), in power-saving mode, or while Kira is hidden off-edge.
4. **Memory Budget:** The renderer must keep decoded frame memory under **~25 MB** (see §3.5).

---

## 2. System Architecture (Modern Android Architecture)

The project follows **Clean Architecture**, **Unidirectional Data Flow (UDF)**, and **SOLID** principles, structured into independent packages/modules to ensure separation of concerns and testability.

### 2.1 Module / Package Structure

```text
com.kira.avatar/
├── app/                        # Entry point, DI (Hilt), settings UI, and permission onboarding
├── core/
│   ├── model/                  # Pure domain models (AvatarRenderState, Direction, ScreenBounds, AvatarInteraction, RenderEvent)
│   └── common/                 # Coroutine dispatchers, abstract clock, math/physics utilities
├── domain/
│   ├── behavior/               # BehaviorEngine, State Machine, Strategy per behavior
│   └── environment/            # EnvironmentContextProvider (Phase 1: baseline; Phase 2: App/Sensors/IME)
├── rendering/
│   ├── api/                    # Abstract AvatarRenderer contract
│   ├── photoreal2d/            # Phase 1 implementation: manifest-driven WebP sequences in Jetpack Compose
│   └── realistic3d/            # [Prepared for Phase 2] Interchangeable 3D implementation
└── overlay/
    ├── service/                # KiraOverlayService (ForegroundService + LifecycleOwner)
    └── window/                 # OverlayWindowController (WindowManager + ComposeView)
```

### 2.2 Conceptual Data Flow Diagram (UDF)

```text
[Touch / Gesture Input] ──┐
[Timer / Random Tick]   ──┼──► [BehaviorEngine (Domain)] ──► StateFlow<AvatarUiState>
[EnvironmentProvider]   ──┤             │                              │
[RenderEvent]           ──┘     (Physics & Bounds)                     ▼
  (AnimationFinished)                                  [OverlayWindowController]
        ▲                                                 ├── Updates LayoutParams (x, y)
        │                                                 └── Passes state to [AvatarRenderer]
        └──────────────────────────────────────────────────────── ├── Phase 1: PhotoReal2DRenderer
                                                                  └── Phase 2: Realistic3DRenderer
```

The renderer reports `RenderEvent.AnimationFinished` back to the engine. This is the only feedback channel from rendering to domain and carries no pixel or frame data.

---

## 3. Digitized Asset Contract & Rendering

### 3.1 Ready-to-Use 2D Asset Structure (Input for `PhotoReal2DRenderer`)
Kira's assets are placed inside `app/src/main/assets/kira/`, organized by action folder, plus a `manifest.json` that describes playback:

```text
assets/kira/
├── manifest.json        # Playback contract (see §3.2) — single source of truth for fps/playback/next
├── idle/                # kira_idle_001.webp ... (standing, side profile)
├── walk/                # kira_walk_001.webp ... (walk cycle, near-side profile)
├── tap_reaction/        # kira_tap_reaction_001.webp ... (front, happy wag)
├── roll_over/           # kira_roll_over_001.webp ... (roll on the back, double-tap trick)
├── lie_down/            # kira_lie_down_001.webp ... (circle and lie down → sleep)
├── sleep/               # kira_sleep_001.webp ... (asleep on the side)
└── get_up/              # kira_get_up_001.webp ... (lying → standing)
```

**Frame format (all actions):**

| Property | Value |
| :--- | :--- |
| Container | Static WebP (not animated), lossy, alpha channel (RGBA) |
| Canvas | `380 × 380` px, identical for every frame of every action |
| Anchor | Bottom-center; the lowest paw sits 2 px above the bottom edge in loop actions |
| Naming | `kira_{action}_{index:03d}.webp`, contiguous from `001` |
| Base direction | `RIGHT` (locomotion and idle face right) |

* **Orientation (`LEFT` / `RIGHT`):** All assets face the manifest's `baseDirection`. The renderer mirrors horizontally (`scaleX = -1f`) when `facingDirection != baseDirection`.
* **Canvas stability:** Within an action the canvas never moves; any vertical/horizontal displacement of the dog inside one-shot actions (e.g. crouching in `lie_down`, legs up in `roll_over`) is intentional. The renderer must **not** re-center frames individually.
* **Automatic Fallback:** If a behavior registered in the engine has no entry in `manifest.json`, `PhotoReal2DRenderer` falls back to `idle`.
* **Ping-pong loops** are pre-baked into the frame sequence (e.g. `idle`, `sleep`); the renderer only needs plain `LOOP`.

### 3.2 Asset Manifest (`manifest.json`)

```json
{
  "schemaVersion": 1,
  "character": "kira",
  "canvas": { "width": 380, "height": 380 },
  "anchor": "BOTTOM_CENTER",
  "baseDirection": "RIGHT",
  "defaultFps": 12,
  "fileNamePattern": "kira_{action}_{index:03d}.webp",
  "actions": {
    "idle":         { "folder": "idle",         "frameCount": 26, "fps": 12, "playback": "LOOP" },
    "walk":         { "folder": "walk",         "frameCount": 13, "fps": 24, "playback": "LOOP" },
    "tap_reaction": { "folder": "tap_reaction", "frameCount": 24, "fps": 12, "playback": "ONCE", "next": "idle" },
    "roll_over":    { "folder": "roll_over",    "frameCount": 28, "fps": 12, "playback": "ONCE", "next": "get_up" },
    "lie_down":     { "folder": "lie_down",     "frameCount": 61, "fps": 12, "playback": "ONCE", "next": "sleep" },
    "sleep":        { "folder": "sleep",        "frameCount": 24, "fps": 12, "playback": "LOOP" },
    "get_up":       { "folder": "get_up",       "frameCount": 31, "fps": 24, "playback": "ONCE", "next": "idle" }
  }
}
```

| Field | Meaning |
| :--- | :--- |
| `fps` | Playback rate for this action. Optional; falls back to `defaultFps`. `walk` is recorded at 30 fps and uses 24 fps to avoid a slow-motion gait. |
| `playback` | `LOOP` repeats forever. `ONCE` plays a single time, then holds the last frame and emits `RenderEvent.AnimationFinished`. |
| `next` | Only for `ONCE`. A **hint** for the engine's default follow-up; the engine owns the final decision (§4.1). |

Kotlin model (`rendering:photoreal2d`, kotlinx.serialization):

```kotlin
@Serializable
data class AnimationManifest(
    val schemaVersion: Int,
    val character: String,
    val canvas: CanvasSize,
    val anchor: Anchor,
    val baseDirection: Direction,
    val defaultFps: Int = 12,
    val fileNamePattern: String,
    val actions: Map<String, ActionSpec>
)

@Serializable data class CanvasSize(val width: Int, val height: Int)

@Serializable enum class Anchor { BOTTOM_CENTER }

@Serializable
data class ActionSpec(
    val folder: String,
    val frameCount: Int,
    val fps: Int? = null,
    val playback: Playback,
    val next: String? = null
)

@Serializable enum class Playback { LOOP, ONCE }
```

The manifest is parsed once at startup and validated (every `next` must reference an existing action; every folder must contain exactly `frameCount` files). A failed validation is a developer error and should fail fast in debug builds.

### 3.3 Rendering Abstraction (`rendering:api`)

The `BehaviorEngine` has no knowledge of pixels, `.webp` files, manifests or 3D meshes. It operates strictly on **normalized coordinates** (`0.0f..1.0f` relative to usable screen bounds), **proportional scale**, and **behavioral state/direction**.

```kotlin
@JvmInline
value class BehaviorId(val value: String)

enum class Direction { LEFT, RIGHT }

enum class VisibilityMode { VISIBLE, HIDDEN_EDGE }

data class AvatarRenderState(
    val actionId: BehaviorId,
    /** Incremented each time the engine (re)starts an action, so the same ONCE action can be replayed. */
    val actionInstance: Long = 0L,
    val facingDirection: Direction = Direction.RIGHT,
    val widthFraction: Float = 0.18f,
    val visibilityMode: VisibilityMode = VisibilityMode.VISIBLE,
    val isAnimating: Boolean = true,
    val isDragging: Boolean = false
)

sealed interface RenderEvent {
    /** Emitted once when a non-looping animation reaches its last frame. */
    data class AnimationFinished(val actionId: BehaviorId, val actionInstance: Long) : RenderEvent
}

interface AvatarRenderer {
    @Composable
    fun Render(
        renderState: AvatarRenderState,
        onInteraction: (AvatarInteraction) -> Unit,
        onRenderEvent: (RenderEvent) -> Unit,
        modifier: Modifier = Modifier
    )
}
```

* **Phase 1 Implementation (`PhotoReal2DRenderer`):** Plays the WebP sequence for `actionId` according to the manifest (fps, `LOOP`/`ONCE`), with alpha transparency, horizontal flip and bottom-center anchoring. Emits `AnimationFinished` for `ONCE` actions. Restarts from frame 1 whenever `actionId` or `actionInstance` changes.
* **Phase 2 Evolution (`Realistic3DRenderer`):** Implements the same interface hosting a transparent 3D view driven by the same `AvatarRenderState`, emitting `AnimationFinished` when its clip ends. No changes to movement or interaction logic.

### 3.4 Behavioral Engine Abstraction (`domain:behavior`)

Each behavior is encapsulated in a dedicated strategy implementing `DogBehaviorStrategy`, enabling new behaviors to be added without altering the central engine:

```kotlin
sealed interface CompletionPolicy {
    /** Ends after a random duration in the range (loops: idle, walk, sleep). */
    data class Timed(val durationRangeMs: LongRange) : CompletionPolicy
    /** Ends when the renderer reports AnimationFinished (one-shots: tap_reaction, lie_down, get_up, roll_over). */
    data object OnAnimationEnd : CompletionPolicy
    /** Ends only on external input (e.g. dragged). */
    data object UntilInterrupted : CompletionPolicy
}

interface DogBehaviorStrategy {
    val id: BehaviorId
    val category: BehaviorCategory
    val baseWeight: Int                 // 0 = never picked by the random selector
    val completion: CompletionPolicy
    val interruptibleBy: Set<AvatarInteractionType>

    fun canExecute(context: EnvironmentSnapshot): Boolean

    /** Behavior that follows when this one completes. Default: back to random selection. */
    fun nextBehavior(context: EnvironmentSnapshot): BehaviorId? = null

    fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds
    ): AvatarPhysicsState
}
```

A `OnAnimationEnd` behavior must also define a safety timeout in the engine (recommended: `3 × expected duration`, fallback `8 s`) so a missing `AnimationFinished` event (e.g. renderer paused) can never freeze the state machine.

### 3.5 Renderer Memory & Decoding Rules
* A decoded `380 × 380` ARGB_8888 frame takes ~564 KB; all 194 frames would take ~107 MB. **Never preload every action.**
* Decode frames at the **on-screen size** (`ImageDecoder` with `setTargetSize`, or `BitmapFactory.Options.inSampleSize`). At `widthFraction = 0.18` on a 1080 px wide screen this is ~195 px, i.e. ~150 KB per frame.
* Keep at most two actions decoded: the **current** action and the manifest's `next` (or the most likely next) action. Evict the rest.
* Decode on `Dispatchers.IO`/`Default`; swap the frame on the main thread only.

### 3.6 App & System Context Readiness (`domain:environment`)

```kotlin
data class EnvironmentSnapshot(
    val isScreenOn: Boolean = true,
    val isDeviceCharging: Boolean = false,
    val timeOfDay: TimeBand = TimeBand.DAY,
    // Prepared for future evolutions (app & device context interaction):
    val foregroundAppCategory: AppCategory = AppCategory.UNKNOWN,
    val isKeyboardVisible: Boolean = false,
    val activeNotificationsCount: Int = 0
)

interface EnvironmentContextProvider {
    val environmentFlow: StateFlow<EnvironmentSnapshot>
}
```

---

## 4. Behavior Catalog (Aligned with MVP Assets)

| Behavior ID (`BehaviorId`) | Asset Folder | Category | Playback | Completion | Description & Physics | Trigger / Transition |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`idle`** | `idle/` | `IDLE` | `LOOP` 12 fps | `Timed` | Kira stands in side profile, attentive. No movement. | Initial state; default after `get_up` and `tap_reaction`. |
| **`walk`** | `walk/` | `LOCOMOTION` | `LOOP` 24 fps | `Timed` | Walks horizontally within allowed margins (`LEFT`/`RIGHT`). Ground speed is tuned so paws don't slide (start at `0.6 × sprite width / s`, user-tunable). | Weighted random selection. |
| **`tap_reaction`** | `tap_reaction/` | `REACTION` | `ONCE` 12 fps | `OnAnimationEnd` | Happy wag facing the user. | **Input:** `Single Tap` while awake. |
| **`roll_over`** | `roll_over/` | `REACTION` | `ONCE` 12 fps | `OnAnimationEnd` | Rolls on her back and returns to lying. | **Input:** `Double Tap` while awake. Followed by `get_up`. |
| **`lie_down`** | `lie_down/` | `REST` | `ONCE` 12 fps | `OnAnimationEnd` | Circles on the spot and lies down. Stationary. | Start of rest (inactivity or weighted random). Followed by `sleep`. |
| **`sleep`** | `sleep/` | `REST` | `LOOP` 12 fps | `Timed` (long) | Sleeps on her side, minimal motion; may lower render rate to save battery. | Only reachable through `lie_down`. |
| **`get_up`** | `get_up/` | `TRANSITION` | `ONCE` 24 fps | `OnAnimationEnd` | Stands up from lying. Stationary. | After `sleep` ends, after `roll_over`, or on `Single`/`Double Tap` during `sleep`. Followed by `idle`. |
| **`dragged`** | *(uses `idle`)* | `REACTION` | `LOOP` | `UntilInterrupted` | Active state while the user drags Kira. | **Input:** `Drag` on Kira, from any state. |
| **`edge_hide`** | *(uses `walk`)* | `SYSTEM` | `LOOP` | `UntilInterrupted` | Slides past the lateral edge out of view. | **Input:** `Drag` released past the outer edge threshold. |

`lie_down`, `get_up`, `tap_reaction` and `roll_over` have `baseWeight = 0` (never chosen by the random selector, only reached through transitions or input). `sleep` is also excluded from random selection: it is entered only via `lie_down`.

### 4.1 State Transitions

```text
                   ┌──────────── Single Tap ───────────► tap_reaction ──(end)──┐
                   │                                                            │
                   ├──────────── Double Tap ───────────► roll_over ──(end)──┐   │
                   │                                                         ▼   ▼
   ┌──► idle ◄─────┴──► walk           sleep ◄──(end)── lie_down        get_up ──(end)──► idle
   │     ▲  └──── random / inactivity ──────────────────────▲              ▲
   │     │                                                                  │
   │     └──────────────────────── (end) ───────────────── get_up ◄── Tap / timeout ── sleep
   │
   └── Drag (any state) ──► dragged ──(release inside)──► idle
                                     └─(release past edge)──► edge_hide ──► hidden (loop suspended)
```

Rules:
1. **Input priority:** `Drag` > `Double Tap` > `Single Tap` > autonomous selection.
2. **During `sleep`:** any tap triggers `get_up` (not `tap_reaction`/`roll_over`), so Kira never jumps from lying to standing.
3. **One-shot interruption:** `lie_down` and `get_up` can be interrupted **only** by `Drag`. `tap_reaction` and `roll_over` ignore further taps until they finish.
4. **Manifest `next` vs. engine:** the engine follows `DogBehaviorStrategy.nextBehavior()`. The manifest `next` documents the intended chain and is used by the renderer only for preloading (§3.5).
5. **Recall from edge:** recalling a hidden Kira (§5.2) restores `idle`.

---

## 5. Overlay UX & Screen-Edge Dismissal

### 5.1 Window Management (`WindowManager`) & Touch Pass-Through
* The overlay is mounted using `WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY` hosting a `ComposeView`.
* Key window flags:
  * `FLAG_NOT_FOCUSABLE` to avoid interfering with the soft keyboard and text input.
  * `FLAG_LAYOUT_NO_LIMITS` to allow partial or full off-screen translation during edge dismissal.
* The overlay window bounds match the avatar's footprint and update dynamically (`updateViewLayout`), leaving the rest of the display free to pass touches through to underlying apps.

### 5.2 Screen-Edge Dismissal (*Edge-Dismiss*) & Recall
1. **Dragging to an Outer Edge:** When the user drags Kira past the left or right edge threshold, the avatar transitions to `edge_hide` and slides out of view.
2. **Unobstructed Screen:** Once hidden off-edge, Kira takes up zero visual space, the animation loop is suspended and all decoded frames are released.
3. **Recall:** The user can bring Kira back at any time via the persistent service notification, a Quick Settings Tile, or the main configuration app.

---

## 6. Android Guidelines, Security & Lifecycle Compliance

1. **Foreground Service:** Managed via a `ForegroundService` (`foregroundServiceType="specialUse"` on Android 14/15) with a persistent notification and a quick "Show / Hide Kira" action.
2. **Jetpack Compose Lifecycle Bridge:** Explicit attachment of `LifecycleOwner`, `SavedStateRegistryOwner`, and `ViewModelStoreOwner` to the `ComposeView` hosted inside `WindowManager`.
3. **Permissions & Battery Optimization:** Runtime check for `Settings.canDrawOverlays(context)` with a guided flow to system settings, `START_STICKY` service recovery, and animation suspension when the screen is off or the avatar is hidden.

---

## 7. Milestone Development Roadmap

* **Milestone 0 — Setup & Core Contracts:** Create Android Studio project, package structure (`core`, `domain`, `rendering`, `overlay`), and core interfaces (`AvatarRenderer`, `RenderEvent`, `DogBehaviorStrategy`, `CompletionPolicy`, `EnvironmentContextProvider`).
* **Milestone 1 — Overlay Service & Edge-Dismiss:** Working prototype with `ForegroundService`, `WindowManager`, `ComposeView`, `Tap`/`Double Tap`/`Drag`, and edge-dismiss with recall.
* **Milestone 2 — Behavioral Engine & Physics:** Implement `BehaviorEngine`, weighted random behaviors (`idle`, `walk`), one-shot chains (`lie_down → sleep → get_up → idle`, `tap_reaction → idle`, `roll_over → get_up → idle`), safety timeouts, screen boundary clamping, and screen-off suspension.
* **Milestone 3 — Kira WebP Asset Integration:** Parse and validate `manifest.json`, hook up the 7 WebP sequences into `PhotoReal2DRenderer`, implement per-action fps and `LOOP`/`ONCE` playback with `AnimationFinished`, target-size decoding with the two-action cache, calibrate proportions and `walk` ground speed.
* **Milestone 4 — Future Evolutions:** Expand behavior catalog (idle variants, sitting, yawning), enable app/system context awareness (`EnvironmentContextProvider`), and implement the 3D renderer (`Realistic3DRenderer`).

---

## Appendix A — Asset Provenance (v1.3 set)

| Action | Source clip | Notes |
| :--- | :--- | :--- |
| `idle` | `PXL_20261213_161543229.mp4` (0.83–1.92 s, 14 frames @ 12 fps) | Side profile, mirrored to face right; tail fully visible; background removed with rembg `birefnet-general`; per-frame camera stabilization; ping-pong baked in (26 frames). |
| `walk` | `PXL_20260411_084322176.mp4` (native frames 57–69) | One stride, seamless loop; per-frame scale compensation (dog approaching camera); cast shadow removed. |
| `tap_reaction` | `kiraV3.mp4` (0–2 s) | Front view, tail wag. |
| `roll_over` | `48746.mp4` (1.5–3.8 s) | Starts and ends lying, front view. |
| `lie_down` | `kiraV9.mp4` (4.8–9.8 s) | Shares crop/scale with `sleep`; last frame equals `sleep` frame 1. |
| `sleep` | `kiraV9.mp4` (9.8–10.9 s) | Ping-pong baked in; cushion removed; muzzle tip slightly clipped by source frame. |
| `get_up` | `PXL_20261213_165424017.mp4` (1.27–2.27 s, 31 frames @ 30 fps, played at 24 fps) | Fixed camera, side view facing right: starts lying on the side (like `sleep`), ends standing in side profile (like `idle`); background removed with rembg `birefnet-general`; scale ramps from the `sleep` framing to the `idle` framing. |
