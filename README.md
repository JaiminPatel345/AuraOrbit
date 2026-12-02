# AuraOrbit 🌍✨ (v3.1.0)

> **NEW in v3.1.0:** **Inverse Sphere** (inside-out full-screen sphere view from the center) and **Tilt-to-Look** (permissionless joystick-style phone tilt control across both normal and Inverse spheres).

**AuraOrbit** is a next-generation Android application featuring a fully interactive 3D sphere that orbits your favorite apps right on your home screen via customizable widgets or a standalone immersive launcher mode. Built on the high-performance libGDX game engine, it leverages a golden angle Fibonacci distribution to plot your apps perfectly in a 3D space, supporting true 120 FPS hardware refresh rates!

<img src="docs/images/homescreen-sphere.png" alt="Homescreen Sphere" width="300">

## 🚀 Core Features (v3.1.0)

**Inverse Sphere Mode (NEW)**
- Step inside the center of the sphere in a full-screen inside-out view where top/bottom/edge apps appear closer and larger while center apps sit farther away
- Enable independently for Permanent Sphere or any individual Widget Sphere, with a top-right `X` close button in widget mode

<img src="docs/images/inverse-sphere.jpg" alt="Inverse Sphere Mode" width="300">

**Tilt-to-Look (NEW)**
- Spin the sphere continuously in any direction by tilting your phone—just like a game controller—until you return to your neutral angle
- Zero extra permissions required (`TYPE_ROTATION_VECTOR`), with a global master switch on the Dashboard and individual overrides per Widget and Permanent Sphere

**3D Sphere Engine**
- Rotate apps with natural quaternion-based momentum at up to 120 FPS (30/60/90/120 selectable)
- Drag-and-drop sphere positioning — center, top, bottom, or anywhere via custom position editor
- Adjustable icon size and rotation speed

**Background & Full-Screen Blur**
- Upload a custom background image or use the default gradient
- Full-screen background blur radius with granular Blur Strength control (0% to 100%)

**Icon Pack Support**
- Apply third-party icon packs (Nova, Apex, Arcticons, etc.) to all apps orbiting your sphere
- Automatically applies across group widgets, app picker, and the central logo

**Independent Widget Spheres (v3.0.0)**
- Create and pin multiple independent 3D widget spheres to your home screen
- Each widget maintains its own app selection, sphere position, scale, blur strength, icon size, orbit color, and custom logo
- Multi-layer widget icons matching home screen (Planet + Color-Tinted Ring + Custom Logo)
- Enhanced widget editor with dedicated app selection dialog and integrated "Add to Home Screen" pin button

**Smart Gesture & Launcher Compatibility (v3.0.0)**
- **Smart Touch Pass-Through:** `TouchOverlayView` separates drag gestures (> 16px) for sphere rotation from quick taps (< 16px). Quick taps pass cleanly to 2D apps in App Drawer / Recent Apps.
- **Samsung One UI Optimization:** Dynamic page-distance calculations for offset-silent launchers, keeping the sphere strictly visible on the selected page.
- **Launcher State Accessibility Integration:** Detects app drawer and recents state across OEM launchers.
- **Compatibility Notice:** Non-intrusive banner on Permanent Sphere configuration page.

**Standalone Sphere Mode**
- Launch AuraOrbit as a fullscreen immersive app from any group widget or app drawer
- Floats over your home screen seamlessly with zero black dimming!

**Performance & Privacy**
- Advanced memory caching for instant sphere loads
- Zero unnecessary permissions — FOSS, no tracking

📖 **Want to see everything AuraOrbit can do? Check out the [Comprehensive Features Guide](features.md).**

## 🛠️ Architecture

AuraOrbit seamlessly merges standard Android UI with a high-performance C++ OpenGL backend via libGDX:
- **`SphereEngine.java`**: The core 3D engine running libGDX (`ApplicationListener`). Uses `DecalBatch` for ultra-fast 3D billboarding and `ModelBatch` for translucent group backdrops.
- **`WidgetEditFragment.java` & `PermanentSphereFragment.java`**: Modern Material 3 configuration fragments for managing 3D widgets and wallpaper settings.
- **`AppFetcher.java`**: The data pipeline directly interfacing with Android's `PackageManager` to pull high-res application icons and convert them safely into OpenGL textures on the fly.

## 📦 How to Build & Install

**AuraOrbit will be available on the Google Play Store very soon!**

In the meantime, you can download the latest signed APK from the Releases page:
👉 **[Download the latest APK](https://github.com/JaiminPatel345/AuraOrbit/releases/latest)**

If you prefer to build it from source, the codebase requires **Java 17+** (due to AGP 8.x) to build correctly. 

**Via Android Studio (Recommended)**
1. Open the project folder in Android Studio.
2. Connect your device (ensure USB Debugging is on).
3. Click the green ▶️ **Run** button.

**Via Command Line (Mac/Linux)**
```bash
# Ensure Java 17 is active in your terminal environment
export JAVA_HOME=/path/to/java/17
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```
*Note: If you have a running emulator or connected device, you can use `./gradlew installDebug` to build and deploy in a single step.*

## ⚙️ Configuration

Once installed, you can open the **AuraOrbit settings dashboard (v3.1.0)** from your launcher to:
- Configure Permanent Sphere wallpaper or create custom 3D Widget Spheres.
- Select which apps appear on your orbit via dedicated app selection dialogs.
- Apply third-party icon packs directly to your 3D sphere.
- Drag and scale the sphere to any position on your screen.
- Adjust full-screen background blur strength (0-100%).
- Set target framerate (30/60/90/120 FPS).
- Pin widgets directly to your home screen.

## 🤝 Contributing

Contributions are welcome! Please check open issues or submit pull requests on [GitHub](https://github.com/JaiminPatel345/AuraOrbit).
