# Project Specifications: Realistic Dog Screen Avatar — Kira (Android / Jetpack Compose)

* **Document Version:** 1.2 (Asset Contract & MVP Architecture Alignment)
* **Target Platform:** Native Android (Min SDK 26 / Android 8.0+ — Target SDK 35 / Android 15)
* **Tech Stack:** Kotlin, Jetpack Compose, Coroutines & Flow, Hilt (Dependency Injection), Android `WindowManager` & `ForegroundService`
* **Product Purpose:** Personal entertainment via a photorealistic overlay ("on top") avatar of the user's own dog (**Kira**), already digitized, living and moving across the smartphone screen. The architecture is modular and strictly decoupled to support future evolutions (switching from 2D photorealistic assets to a realistic 3D model, adding new behaviors, context awareness, and interaction with open apps).

---

## 1. Core Objectives & Requirements

### 1.1 Functional Requirements (MVP - Phase 1)
1. **2D Photorealistic Rendering with Transparency:** Display pre-digitized frame sequences of Kira (`.webp` format with alpha channel, bottom-center anchored) on top of any OS screen.
2. **Proportions & Ergonomics:** Dynamic sizing proportional to the smartphone screen width (recommended default: `16% – 20%` of screen width), anchored at the base of the paws (*bottom-center anchor*), configurable by the user so it does not obstruct the keyboard or navigation buttons.
3. **Autonomous & Extensible Behavioral Engine:**
   * Weighted random autonomous behaviors.
   * Immediate reaction to direct user interaction (`Single Tap`, `Double Tap`, `Drag`).
   * Modular strategy-based design to register new behaviors without modifying the core engine.
4. **Edge-Dismiss / Screen-Edge Hiding ("Do Not Disturb" Mode):**
   * Dragging Kira toward the outer lateral edges (left or right) beyond a defined threshold causes the avatar to **slide out of view**, leaving the screen unobstructed while offering quick ways to recall her when desired.
5. **Touch Pass-Through:** The overlay intercepts touch events **exclusively** within the avatar's bounding box; the rest of the screen remains completely interactive for underlying system or third-party apps.

### 1.2 Non-Functional Requirements & Future-Proofing
1. **Seamless 2D → 3D Switch:** Movement logic, states, and input handling are completely agnostic to the rendering technology. Replacing the 2D photorealistic renderer with a 3D model will only require a new implementation of the `AvatarRenderer` contract.
2. **Context-Awareness Readiness (App/System Interaction):** In Phase 1, the avatar does not interact with open apps, but the architecture includes an event-observation layer (`EnvironmentContextProvider`) ready to ingest future signals such as foreground app category, keyboard (IME) visibility, battery level, time of day, notifications, or device sensors.
3. **Power Efficiency:** Automatic suspension of animation and rendering loops when the screen is off (`ACTION_SCREEN_OFF`), in power-saving mode, or while Kira is hidden off-edge.

---

## 2. System Architecture (Modern Android Architecture)

The project follows **Clean Architecture**, **Unidirectional Data Flow (UDF)**, and **SOLID** principles, structured into independent packages/modules to ensure separation of concerns and testability.

### 2.1 Module / Package Structure

```text
com.kira.avatar/
├── app/                        # Entry point, DI (Hilt), settings UI, and permission onboarding
├── core/
│   ├── model/                  # Pure domain models (AvatarRenderState, Direction, ScreenBounds, AvatarInteraction)
│   └── common/                 # Coroutine dispatchers, abstract clock, math/physics utilities
├── domain/
│   ├── behavior/               # BehaviorEngine, State Machine, Strategy per behavior
│   └── environment/            # EnvironmentContextProvider (Phase 1: baseline; Phase 2: App/Sensors/IME)
├── rendering/
│   ├── api/                    # Abstract AvatarRenderer contract
│   ├── photoreal2d/            # Phase 1 implementation: 12fps WebP sequences in Jetpack Compose
│   └── realistic3d/            # [Prepared for Phase 2] Interchangeable 3D implementation
└── overlay/
    ├── service/                # KiraOverlayService (ForegroundService + LifecycleOwner)
    └── window/                 # OverlayWindowController (WindowManager + ComposeView)
```

### 2.2 Conceptual Data Flow Diagram (UDF)

```text
[Touch / Gesture Input] ──┐
[Timer / Random Tick]   ──┼──► [BehaviorEngine (Domain)] ──► StateFlow<AvatarUiState>
[EnvironmentProvider]   ──┘             │                              │
(Prepared for Phase 2)          (Physics & Bounds)                     ▼
                                                       [OverlayWindowController]
                                                          ├── Updates LayoutParams (x, y)
                                                          └── Passes state to [AvatarRenderer]
                                                                ├── Phase 1: PhotoReal2DRenderer
                                                                └── Phase 2: Realistic3DRenderer
```

---

## 3. Digitized Asset Contract & Rendering

### 3.1 Ready-to-Use 2D Asset Structure (Input for `PhotoReal2DRenderer`)
Kira's assets are placed inside `app/src/main/assets/kira/` organized by action folder, containing background-removed `.webp` frames aligned to the base of the paws (*bottom-center anchor*) and scaled for mobile (max dimension ~`380px`, played back at `12 fps` by default):

```text
assets/kira/
├── idle/          # kira_idle_001.webp ... (standing/attentive)
├── walk/          # kira_walk_001.webp ... (side walk cycle)
├── tap_reaction/  # kira_tap_reaction_001.webp ... (tap reaction / happy wag)
└── sleep/         # kira_sleep_001.webp ... (resting / curled up)
```

* **Orientation (`LEFT` / `RIGHT`):** Locomotion assets face a single base direction and are horizontally mirrored (`scaleX = -1f`) by the renderer when needed.
* **Automatic Fallback:** If a behavior registered in the engine does not yet have a dedicated asset folder, `PhotoReal2DRenderer` gracefully falls back to `idle`.

### 3.2 Rendering Abstraction (`rendering:api`)

The `BehaviorEngine` has no knowledge of pixels, `.webp` files, or 3D meshes. It operates strictly on **normalized coordinates** (`0.0f..1.0f` relative to usable screen bounds), **proportional scale**, and **behavioral state/direction**.

```kotlin
@JvmInline
value class BehaviorId(val value: String)

enum class Direction { LEFT, RIGHT }

enum class VisibilityMode { VISIBLE, HIDDEN_EDGE }

data class AvatarRenderState(
    val actionId: BehaviorId,
    val facingDirection: Direction = Direction.RIGHT,
    val widthFraction: Float = 0.18f,
    val visibilityMode: VisibilityMode = VisibilityMode.VISIBLE,
    val isAnimating: Boolean = true,
    val isDragging: Boolean = false
)

interface AvatarRenderer {
    @Composable
    fun Render(
        renderState: AvatarRenderState,
        onInteraction: (AvatarInteraction) -> Unit,
        modifier: Modifier = Modifier
    )
}
```

* **Phase 1 Implementation (`PhotoReal2DRenderer`):** Loads and plays the `.webp` sequence matching `actionId` at 12 fps with alpha transparency, horizontal flip, and bottom-center anchoring.
* **Phase 2 Evolution (`Realistic3DRenderer`):** Implements the exact same `AvatarRenderer` interface hosting a transparent 3D view driven by the same `AvatarRenderState`, requiring zero changes to movement or interaction logic.

### 3.3 Behavioral Engine Abstraction (`domain:behavior`)

Each behavior is encapsulated in a dedicated strategy implementing `DogBehaviorStrategy`, enabling new behaviors to be added without altering the central engine:

```kotlin
interface DogBehaviorStrategy {
    val id: BehaviorId
    val category: BehaviorCategory
    val baseWeight: Int
    val durationRangeMs: LongRange

    fun canExecute(context: EnvironmentSnapshot): Boolean

    fun onTick(
        deltaTimeMs: Long,
        currentState: AvatarPhysicsState,
        bounds: ScreenBounds
    ): AvatarPhysicsState
}
```

### 3.4 App & System Context Readiness (`domain:environment`)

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

| Behavior ID (`BehaviorId`) | MVP Asset Folder | Category | Description & Physics | Trigger / Transition |
| :--- | :--- | :--- | :--- | :--- |
| **`idle`** | `assets/kira/idle/` | `IDLE` | Kira stands/sits attentively and watches the screen. | Initial state and short pause between actions. |
| **`walk`** | `assets/kira/walk/` | `LOCOMOTION` | Walks horizontally within allowed screen margins (`LEFT`/`RIGHT`). | Weighted random selection. |
| **`tap_reaction`** | `assets/kira/tap_reaction/` | `REACTION` | Happy/attentive reaction upon direct touch. | **Input:** `Single Tap` or `Double Tap` on Kira. |
| **`sleep`** | `assets/kira/sleep/` | `REST` | Rests/sleeps, reducing visual activity and battery usage. | After inactivity or weighted random selection. |
| **`dragged`** | *(uses `idle`)* | `REACTION` | Active state while the user drags Kira across the screen. | **Input:** `Drag` on Kira. |
| **`edge_hide`** | *(uses `walk`)* | `SYSTEM` | Slides past the lateral screen edge out of view. | **Input:** `Drag` released past the outer edge threshold. |

*(Additional random behaviors, double-tap tricks, or app-aware contextual strategies can be registered later by adding new `DogBehaviorStrategy` implementations and corresponding asset folders).*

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
2. **Unobstructed Screen:** Once hidden off-edge, Kira takes up zero visual space and the animation loop is suspended.
3. **Recall:** The user can bring Kira back at any time via the persistent service notification, a Quick Settings Tile, or the main configuration app.

---

## 6. Android Guidelines, Security & Lifecycle Compliance

1. **Foreground Service:** Managed via a `ForegroundService` (`foregroundServiceType="specialUse"` on Android 14/15) with a persistent notification and a quick "Show / Hide Kira" action.
2. **Jetpack Compose Lifecycle Bridge:** Explicit attachment of `LifecycleOwner`, `SavedStateRegistryOwner`, and `ViewModelStoreOwner` to the `ComposeView` hosted inside `WindowManager`.
3. **Permissions & Battery Optimization:** Runtime check for `Settings.canDrawOverlays(context)` with a guided flow to system settings, `START_STICKY` service recovery, and animation suspension when the screen is off or the avatar is hidden.

---

## 7. Milestone Development Roadmap

* **Milestone 0 — Setup & Core Contracts:** Create Android Studio project, package structure (`core`, `domain`, `rendering`, `overlay`), and core interfaces (`AvatarRenderer`, `DogBehaviorStrategy`, `EnvironmentContextProvider`).
* **Milestone 1 — Overlay Service & Edge-Dismiss:** Working prototype with `ForegroundService`, `WindowManager`, `ComposeView`, `Tap`/`Double Tap`/`Drag`, and edge-dismiss with recall.
* **Milestone 2 — Behavioral Engine & Physics:** Implement `BehaviorEngine`, weighted random behaviors (`idle`, `walk`, `sleep`, `tap_reaction`), screen boundary clamping, and screen-off suspension.
* **Milestone 3 — Kira WebP Asset Integration:** Hook up digitized `.webp` sequences into `PhotoReal2DRenderer` (`assets/kira/`), calibrate mobile proportions, and verify smooth 12 fps playback.
* **Milestone 4 — Future Evolutions:** Expand behavior catalog, enable app/system context awareness (`EnvironmentContextProvider`), and implement the 3D renderer (`Realistic3DRenderer`).
