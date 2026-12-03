# Reeya AI

Reeya is a server-powered, permission-first personal AI assistant. The Android app is the interface and controller; AI inference, chat history, memory, projects, files, research integration and device coordination run through the Reeya cloud API. The Android app does not download or run a local language model.

## Android device access foundation
The Android companion now provides user-initiated access flows for:
- Opening installed apps through Android launcher intents.
- Selecting individual files and documents through the Storage Access Framework.
- Selecting photos through Android's photo picker/document picker.
- Requesting camera, microphone, contacts, calendar, and notification runtime permissions.
- Opening Android's notification-access settings and Reeya's app-permission settings.
- Shortcuts to supported Wi-Fi, Bluetooth, display, sound, location, battery, accessibility, and security settings pages.
- A power-controls explanation that directs the user to Android's physical/system power menu.

This is a permission foundation, not unrestricted device control. Android does not expose a public API for ordinary apps to force a full shutdown, restart, or power-on. Reeya can open supported settings pages, but turning the phone off/restarting or powering it on still requires the system power menu or physical power button (unless a manufacturer supplies a privileged integration). Android sandboxes app-private data; Reeya cannot read another app's private database, bypass lock screens, silently record, or grant itself special access. Notification reading requires the user to explicitly enable notification access in Android Settings. Accessibility automation, if later added, will be separately opt-in and visibly disclosed. Destructive, financial, messaging, and security-sensitive actions must have confirmation steps.

## Deploy the Reeya cloud backend

The backend no longer expects Ollama or a model running on the phone. Deploy the `backend/` directory as the Render web service with:

- Build command: `pip install -r requirements.txt`
- Start command: `uvicorn main:app --host 0.0.0.0 --port $PORT`
- Root directory: `backend`

Configure these environment variables in the Render service:

| Variable | Purpose |
|---|---|
| `AI_BASE_URL` | OpenAI-compatible inference endpoint; defaults to the Gemini OpenAI-compatible endpoint `https://generativelanguage.googleapis.com/v1beta/openai` |
| `AI_API_KEY` | Secret key for the selected hosted inference provider |
| `AI_MODEL` | Model name accepted by that provider; defaults to `gemini-3.8-flash` |
| `TAVILY_API_KEY` | Optional key for live web research |
| `REEYA_DATA_DIR` | Persistent data directory; use `/var/data` when a Render disk is mounted |

**Important:** Render does not provide model inference merely because the API is deployed. Reeya's AI chat remains unavailable until a hosted inference provider and valid API key are configured. Provider usage may have costs or rate limits. The default is Gemini 3.8 Flash through Google AI Studio, which currently offers a free tier for selected models. Google states that free-tier prompts and outputs may be used to improve its products; choose a paid tier or another provider if that data policy is not acceptable. The API remains configurable for other OpenAI-compatible providers.

The new cloud API exposes `/cloud/chat`, `/cloud/chat/history`, `/cloud/memory`, `/cloud/projects`, `/cloud/files`, `/cloud/research`, `/cloud/devices`, and `/cloud/tasks`. Android sends a private high-entropy `X-Reeya-Profile` key to scope the user's data. Keep that key private.

**Persistence warning:** The current cloud database and uploaded files use SQLite and server filesystem storage. A Render service without a persistent disk can lose them on redeploy/restart. Attach persistent storage and set `REEYA_DATA_DIR`, or migrate to managed database/object storage before treating the data as durable.

## Platforms
Android is the first device target. Desktop agents, iOS companion support, smart-home integrations, deeper notification workflows, and full assistant-to-device command routing remain future work and must be implemented and tested separately.


## Distributed multiscreen workspace (initial implementation)
Open `web/workspace.html` on each screen using the same reachable Reeya API address. Each browser registers as a device, sends heartbeats, receives tasks assigned to it, and runs those tasks through the configured local Ollama model. The dashboard supports shared/independent mode selection, device status, voice dictation where the browser supports the Web Speech API, task assignment, and local movable/resizable note windows. The chat home page links to the workspace.

The first task router uses in-memory queues: tasks and device registrations are lost when the backend restarts. AI workers currently perform model-based reasoning and drafting only; they do not autonomously browse the web, control arbitrary apps, or synchronise live window positions/content between screens. Those capabilities require dedicated browser/search tools, authenticated device agents, persistent storage, and a real-time event channel. Use `REEYA_WORKSPACE_TOKEN` as a shared bearer token when pairing devices; without it, the workspace API is suitable only for local development on a trusted network. Do not expose this API to the public internet without HTTPS, per-device authentication, authorization, and rate limits.


## Reeya advanced companion and lab-inspired workspace
The multiscreen workspace now includes an original holographic-style visual theme, voice shortcuts (where supported by the browser), an AI project planner that decomposes a goal into parallel subtasks and distributes them to online screens, and service/device registration diagnostics. Voice shortcuts include "Reeya plan [project]", "Reeya assign [task]", "Reeya add window", "Reeya show TV mode", and "Reeya check system". The cloud planner uses the configured hosted AI provider. The new Android cloud task queue stores tasks persistently; native worker agents still need to be implemented before connected phones/computers can execute distributed workloads.

These are practical software features inspired by the idea of a sophisticated fictional AI assistant. They are not movie-grade holograms. The diagnostics endpoint reports Reeya backend/model availability and connected Reeya workspace clients; it does not inspect the phone's complete hardware health or other apps. Browser voice recognition depends on browser support and microphone permission. Multi-device workers share the same backend and model, so actual parallel throughput depends on the host's CPU/GPU and model capacity. Live synchronized cross-screen window movement, full desktop control, always-listening wake-word detection, and TV casting are not included yet.


## Reeya companion voice and avatar (first web implementation)
The multiscreen workspace now includes an original animated holographic-style companion avatar with AV (avatar) and V (voice-only) display modes, a conversational panel connected to the existing `/chat` endpoint, browser speech output using an available installed voice, and an opt-in continuous wake-phrase listener. Recognised phrases include "Hey Reeya", "Hey Ree", "Eyyy Ree", "Ey Ree", "Yooh Ree", "Yoo Ree", "Yo Ree", "Reeya wake up", and "Come here Reeya". A wake phrase can open the companion and start a conversation; words spoken after the phrase are sent as the first message.

Wake listening is off by default and requires microphone permission. Browser/Android versions may suspend recognition in the background or stop it when the screen locks; always-listening reliability is not guaranteed. Voice gender and availability depend on installed system speech voices. Conversation history is stored locally in that browser only; it is not yet encrypted or synchronised across devices. This is a 2D/2.5D browser avatar, not a physical hologram or full 3D character. The companion is an AI assistant, not a human friend or substitute for real relationships.


## User-controlled persistent memory and device pairing
Say or type "Remember that ..." to save a fact, and "What do you remember about me?" to review saved items. Memories are stored in SQLite on the Reeya backend, not only in browser storage. Users can inspect and individually remove memories, or clear the profile. Reeya includes approved saved items in companion chat context.

Each browser creates a high-entropy profile key. To sync memories across devices, choose "Pair another device": leave the field blank on the source device to reveal its key, then paste that key on the other device. The same key addresses the same private memory profile. The server stores only a SHA-256 digest of the key. Protect it like a password. Use HTTPS on networks you do not fully trust, keep the SQLite file private, and back it up securely. The key is stored in browser localStorage. Do not save passwords, payment details, or other secrets as companion memories.


## Live multi-screen collaboration and screen sharing
The workspace includes a WebSocket room for shared notes/windows and WebRTC signaling. The "Share this screen" button uses the browser's native screen-capture picker; the user explicitly chooses what to share. Screen video is sent peer-to-peer using WebRTC and is not recorded or stored by the Reeya server.

Requirements and limits:
- Open the workspace on both devices and connect them to the same Reeya backend. WebSocket connectivity is required.
- Screen capture requires a supported browser, a secure context (HTTPS or localhost), and explicit user action/selection. Android browser support varies; protected content may not be capturable.
- WebRTC uses a public STUN service. Some mobile/carrier networks require a TURN relay, which is not bundled; cross-network connectivity is not guaranteed.
- Realtime room and shared-window cache are in memory and reset when the backend restarts. This initial relay is not production-secured; use only on a trusted private network until authenticated pairing and WSS deployment are configured.
- Existing planner distributes reasoning tasks across connected devices; it does not yet create autonomous browser agents or bypass OS permissions.
- Avatar remains a 2.5D SVG/CSS character. True 3D model and facial rig remain a separate renderer/asset task.


### Avatar rendering status
The companion avatar has additional perspective, depth layering, animated orientation and state-reactive presentation. This is a CSS/SVG pseudo-3D holographic treatment, not a full 3D skinned character model. A true 3D face/body with lip-sync and expressive rigging requires a dedicated model asset and renderer.


## Reeya distributed device pool (resource-aware scheduling)
Connected Reeya clients report browser-visible device hints (logical CPU core count, approximate device memory where supported, battery percentage/charging state when available) and an explicit heavy-work opt-in. The scheduler tracks task slots, avoids overloading opted-out/low-battery devices, and routes light/medium/heavy jobs only to devices that meet configured thresholds. Heavy jobs require explicit opt-in, at least 8 GB reported device memory, 6 logical CPU cores, and either at least 40% battery or charging. Serious/critical thermal state is excluded when a native agent reports it.

Important limits:
- Browser-reported memory is an approximate device-class hint, not live free RAM. Browser APIs do not expose trustworthy system-wide CPU utilisation or thermal readings on every platform. Missing metrics are treated conservatively.
- The initial web worker still calls the configured Reeya `/chat` backend, so it distributes task orchestration but does not yet run independent local model inference on each phone. True distributed model compute requires a native local worker/runtime on each device and a secure task-execution protocol.
- Physical RAM and CPU cores cannot be pooled into one OS-level shared memory space by an ordinary app. Reeya distributes independent work and returns results to the main controller. Keep concurrency conservative to avoid heat, battery drain and slowdowns.
- Device/task state is currently in-memory. Add persistent storage, authenticated per-device identities, signed task payloads and encrypted transport before public deployment.


## Device installation targets
The Android app is configured as one universal APK for compatible Android phones, tablets, Android TV devices and Android TV boxes. The manifest declares touchscreen optional and includes the Android TV Leanback launcher category, so TV launchers can expose Reeya where supported. Each physical device gets its own generated device ID and joins the same Reeya server separately.

Native Android registration reports logical CPU core count, total device memory, battery/charging and thermal state where supported. New native registrations default to one concurrent task and heavy-work opt-in OFF. This is deliberately conservative: the current Android app reports resources and joins the device registry, but it does not yet execute distributed local model inference or automatically borrow GPU compute. TV/TV-box support depends on vendor Android version, hardware and available system services.

Install the latest successful APK from the Android Actions workflow artifact named `Reeya-AI-android-debug-apk`: https://github.com/mkayflorida-lang/Reeya-AI/actions/workflows/android.yml . Download the artifact ZIP, extract the APK, and install it on each device. Debug builds may require enabling installation from the chosen file manager/browser. A signed release build is needed for public distribution.

Android CI installs the current Android SDK platform tools explicitly; the deprecated `tools` SDK package is intentionally excluded from the build setup.
