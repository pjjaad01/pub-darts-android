# Pub Darts Pro (Android Portrait Standalone APK)

Offline two-player portrait darts game for Android (**2-Player Pass & Play** + optional **1P vs CPU**), built with the exact same zero-dependency Android WebView + Gradle + GitHub Actions pipeline as Stunt Bike Rider.

## Features
- **Custom Pixel-Art Sprites:** Bristle dartboard calibrated pixel-for-pixel to standard polar rings, red/white (Player 1) & blue/white (Player 2) flights, animated aiming/throwing hands, and parabolic 3D dart flight.
- **2-Player Pass & Play + vs CPU:** Editable player names, clear turn-handoff summary modal between players, and 3 CPU difficulty tiers (Pub Novice, League Pro, Champion).
- **4 Classic Darts Modes:**
  - **501 Classic** & **301 Sprint** (Straight Out or Double Out, Best of 1 / 3 / 5 legs, live smart Checkout Guide).
  - **Cricket** (15–20 & Bull chalkboard marks `/`, `✕`, `⊗` + overflow scoring).
  - **Around the Clock** (1 → 20 → Bull with live target highlight).
- **Two Tactile Throw Styles (toggle anytime mid-match):**
  - **Swipe-Up Flick:** Touch the dartboard to aim, then flick upward in the lower throw deck with a live green power sweet-spot meter.
  - **Aim-Lock Tap:** Tap the board to lock your target spot, then tap the throw zone on the green timing bar.
- **Synthesized Pub Audio & Haptics:** Sisal bristle thud, wire clink, treble/bullseye chimes, 180! crowd fanfare, bust buzzer, and native Android vibration feedback.

## Build the `.apk` on GitHub
1. Create a new empty repository on [github.com/new](https://github.com/new) (e.g. `pub-darts-android`).
2. Push this folder to `main`:
   ```bash
   git remote add origin https://github.com/pjjaad01/pub-darts-android.git
   git push -u origin main
   ```
3. Open **Actions → Build Pub Darts Pro APK → Artifacts** and download **`Pub-Darts-Pro-v1.1.apk`**.
4. Transfer to your Android phone and install!
