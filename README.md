# Reeya AI

Reeya is a server-powered personal AI assistant. The Android app is her holographic interface and device controller. AI inference, conversation history, memory, projects, uploaded files, research and device coordination run through the Reeya cloud API. **No local language model is downloaded or run on the phone.**

## Current implementation

### Android companion
- Holographic orb and translucent violet/cyan interface.
- Server-connected chat and server-side conversation history.
- Push-to-talk speech recognition and spoken replies using an available English system voice; a female-labelled voice is selected when the device exposes one.
- Cloud-backed memory that is inserted into Reeya's AI context.
- Cloud projects with editable notes.
- Upload files to Reeya Cloud and download project attachments.
- Image upload and multimodal vision requests through the configured model.
- Chat modes for research, coding, creator assistance, planning and vision.
- Profile-key pairing controls and cloud device registration.
- Permission-based shortcuts to launch installed apps, open Android Settings, camera, app permission settings and notification-access settings. Contacts/calendar permissions are requested by the user.

### Reeya cloud backend
- OpenAI-compatible hosted inference adapter; no Ollama dependency and no on-device inference.
- Profile-scoped chat history, memories, projects, files, device registry and task queue in SQLite.
- Live web research through Tavily when configured.
- Cloud task planning and a device task queue.
- Profile-key protected REST endpoints.
- WebSocket collaboration rooms scoped by a hash of the private profile key.
- Static web companion and multiscreen workspace served under `/web/`.

### Multiscreen web workspace
- Register browser screens and supported device clients to one private Reeya profile.
- Queue and assign tasks to registered browser agents.
- Floating, draggable note/result windows.
- Shared notes/windows over WebSockets.
- User-initiated screen sharing through WebRTC; screen video is peer-to-peer.
- Browser voice dictation where supported.
- Open it at `https://YOUR-REEYA-SERVER/web/workspace.html`.

## Cloud deployment

Deploy the `backend/` directory as the Render web service:

- Root directory: `backend`
- Build command: `pip install -r requirements.txt`
- Start command: `uvicorn main:app --host 0.0.0.0 --port $PORT`

### Environment variables

| Variable | Purpose |
|---|---|
| `AI_API_KEY` | Required secret for hosted AI inference |
| `AI_BASE_URL` | Optional OpenAI-compatible API base URL; defaults to Google's Gemini OpenAI-compatible endpoint |
| `AI_MODEL` | Optional model; defaults to `gemini-3.8-flash` |
| `TAVILY_API_KEY` | Optional live web research |
| `REEYA_DATA_DIR` | Persistent storage directory; set to `/var/data` when a Render disk is mounted |

The default model is Gemini 3.8 Flash. Google currently offers a free tier for selected Gemini models, but the free-tier terms state that prompts and outputs may be used to improve Google products. Choose another provider or a paid tier if that data policy is not acceptable. Free tiers have rate limits and can change. The API provider is configurable without changing the Android app.

**AI will not answer until `AI_API_KEY` is configured in Render.** Add it in Render Dashboard → Reeya service → Environment. Do not put the key in Android code, GitHub, or a chat message.

**Persistence warning:** SQLite and uploaded files are stored on the server filesystem. A Render service without a persistent disk can lose data on redeploy/restart. Attach persistent storage and set `REEYA_DATA_DIR=/var/data`, or migrate to managed database/object storage before relying on durable files and memory.

### API routes

- `GET /health`, `GET /cloud/status`
- `POST /cloud/chat`, `GET/DELETE /cloud/chat/history`
- `GET/POST/DELETE /cloud/memory`
- `GET/POST/PUT/DELETE /cloud/projects`
- `POST/GET /cloud/files`, `GET /cloud/files/{id}/download`
- `POST /cloud/research`
- `POST/GET/DELETE /cloud/devices` plus device heartbeat
- `POST/GET /cloud/tasks` plus worker task/result routes
- `POST /assistant/plan`, `GET /assistant/capabilities`, `GET /assistant/diagnostics`
- `/realtime/{room}/{device_id}` WebSocket collaboration

Every cloud data request uses the private `X-Reeya-Profile` key. Copy it from Android Settings → Device Pairing and paste it into the web workspace on another device. Treat it like a password.

## Important limits — not yet complete

These are not claimed as finished features:
- Always-listening background wake word and fully duplex, low-latency voice.
- Native Windows, macOS, iOS, Android TV and TV-box worker agents.
- Native Android devices executing queued workloads in the background.
- Full remote control of another phone/computer, arbitrary app automation or unrestricted access to private app data.
- Live TV casting/projection and a complete synchronized multi-window desktop shell.
- True distributed CPU/GPU compute. Reeya can queue independent tasks, but physical RAM and CPU are not merged into one pool. Browser workers currently call the cloud AI service rather than running independent local models.
- Android does not allow ordinary apps to silently power off, restart or turn on a fully powered-off device.

All device access must remain permission-based. Sensitive actions should require explicit confirmation. Device and OS capabilities vary by manufacturer and platform.

## Android build

GitHub Actions builds the Android debug APK from the `server-powered-rebuild` branch and uploads the `Reeya-AI-android-debug-apk` artifact. Android is the first client; other native clients are future work.
