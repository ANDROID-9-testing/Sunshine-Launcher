# Android port (experimental)

This folder is an experimental Android (bionic/arm64) packaging attempt for Sable Jolt Physics.

## Credits / upstream projects

- **Sable Jolt Physics** by DeusSixik — source: https://github.com/DeusSixik/Sable-Jolt-Physics — license: GPLv3 (see `LICENSE.txt`).
- **jolt-jni** by Stephen Gold (stephengold) — source: https://github.com/stephengold/jolt-jni — license: MIT. Used to build the Android arm64 native (`libjoltjni.so`).
- **Jolt Physics** by Jorrit Rouwe — https://github.com/jrouwe/JoltPhysics — MIT license.
- **Sable** by ryanhcode / Create Simulated — https://github.com/ryanhcode/sable — original physics mod this integrates with.

## Notes

- The upstream mod bundles desktop jolt-jni natives. Android needs a **bionic arm64-v8a** build of `libjoltjni.so` (same jolt-jni version line as used by this mod: 6.1.1).
- `JoltNative.java` is patched to detect Android and load `android/aarch64/com/github/stephengold/libjoltjni.so`.
- Built jars/artifacts are experimental and not released.

## Build result (experimental)

- Built jars (no GitHub release): `sable-jolt-physics-android/dist/`
- Android native used: `jolt-jni-Android 6.1.1 SpRelease` from Maven Central (arm64-v8a `libjoltjni.so` extracted into resources).
- Note: upstream mod bundles Dp (double-precision) natives on desktop; Maven only published Sp for Android 6.1.1. This may cause incompatibility — needs device testing.

## SableBetterTPS optimizations merged (experimental)

- Ported non-Rapier SableBetterTPS optimizations (collision/voxel scan, ticket, tracking, storage, lifecycle) into this jar.
- Rapier-specific mixins/native optimizations were NOT included (Jolt backend is kept).
- Source credit: **SableBetterTPS** by MoePus — https://github.com/MoePus/SableBetterTPS — license: PolyForm Shield 1.0.0 (see upstream repo).
