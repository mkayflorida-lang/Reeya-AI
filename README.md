# Reeya AI

Reeya is a permission-first personal AI assistant. This repository contains an Android companion, a responsive web chat client, and a local-first FastAPI/Ollama backend.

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

## Run the AI backend
1. Install Python 3.11+ and Ollama.
2. Run: `ollama pull llama3.2:3b`
3. In backend/: `pip install -r requirements.txt`
4. Start: `uvicorn main:app --host 0.0.0.0 --port 8000`
5. Open web/index.html and set the API address to the backend URL.

The backend uses Ollama at http://127.0.0.1:11434 by default. Set OLLAMA_BASE_URL and OLLAMA_MODEL to customize it. Keep this development API on a trusted network; do not expose it publicly.

## Platforms
Android is the first device target. Desktop agents, iOS companion support, smart-home integrations, deeper notification workflows, and full assistant-to-device command routing remain future work and must be implemented and tested separately.
