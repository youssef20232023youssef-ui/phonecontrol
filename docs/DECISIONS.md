# Decisions (deviations from the master prompt, with reasons)
1. **No Hilt** → manual `Graph` service locator. Reason: could not compile here; KSP/Hilt misconfiguration is the most common first-build failure.
2. **No Room** → JSON-lines log (`actions.jsonl`) and `clients.json`. Same reason; data is tiny.
3. **org.json instead of kotlinx.serialization** for JSON-RPC (no compiler plugin).
4. **cloudflared**: `CGO_ENABLED=0 GOOS=linux` static build + `android_dns.go` (copied into cmd/cloudflared) instead of NDK/`GOOS=android`. Avoids NDK toolchain risk; DNS fix is the documented critical part. Not device-tested.
5. **Alpha fallback (WebP/PNG sequence)** not implemented; `Debug → Alpha Test` + automatic probe report the problem instead.
6. **ADB pairing** relies on libadb-android (JitPack `com.github.MuntashirAkon:libadb-android`). Keys: RSA-2048 self-signed (BouncyCastle), private key AES-GCM-wrapped by an Android Keystore key.
7. **Accessibility-only mode** added as a third method so the app is usable without Shizuku/ADB.
8. **Clipboard read** uses a momentary transparent activity (Android 10+ restriction).
9. **Batch confirmation**: after "allow this time", the same client+category is allowed for 8 s (not for sensitive actions).
10. **No `success` animation per step** (4 s clip would fight rapid calls); success/error are shown on failures, `set_robot_state`, or `say_to_user(emotion=happy)`.
11. **Robot window** = full 640 canvas (+ bubble area while shown); transparent areas inside it still intercept touches there.
12. Wrapper jar not shipped (binary). CI uses `gradle/actions/setup-gradle` with Gradle 8.9.
