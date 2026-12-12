# Architecture
```
MCP client (Claude…) ──HTTPS──> Cloudflare edge ──> cloudflared (libcloudflared.so, child process)
                                                     └─> Ktor CIO 127.0.0.1:<random>  POST /mcp/<token>
McpServer ─ JSON-RPC (initialize, tools/list, tools/call, ping, prompts, resources) ─ sessions (Mcp-Session-Id)
   └─ ActionPipeline: RateLimiter → PermissionBroker (Allow/Ask/Deny, sensitive confirm, dialogs) → robot bubble + state
                      → Tool handler → ControlEngine → (ShizukuShell | AdbShell | Accessibility) → log → result
overlay/  MouseOverlay (CursorView + fx WebView, NOT_TOUCHABLE)  RobotOverlay (touchable)  OverlayManager (dialogs, capture-hide)
robot/    RobotStateMachine (manifest.json + BFS)  RobotController (conflating queue, bubbles)  RobotWebView (assets/player/*)
service/  McpForegroundService (specialUse FGS, tunnel recovery, session limit)  PhoneAccessibilityService  PhoneNotificationListener
control/  ShellRunner, ShizukuShell (UserService, AIDL, pipe), AdbShell (libadb, mDNS, RemoteInput pairing), KeyVault, ControlEngine
```
Backend choice: Shizuku/ADB shell for tap/swipe/key/screencap when ready; AccessibilityService for UI tree, focus, SET_TEXT/PASTE, gestures & screenshots (Android 11+) as fallback.
Package: `com.phonecontrol`. UI: Compose screens in `ui/` (state-based navigation, no nav library).
