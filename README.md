# Reeya AI

Reeya is a permission-first personal AI assistant. This repository contains an Android companion, a responsive web chat client, and a local-first FastAPI/Ollama backend.

## Run the AI backend
1. Install Python 3.11+ and Ollama.
2. Run: `ollama pull llama3.2:3b`
3. In backend/: `pip install -r requirements.txt`
4. Start: `uvicorn main:app --host 0.0.0.0 --port 8000`
5. Open web/index.html and set the API address to the backend URL.

The backend uses Ollama at http://127.0.0.1:11434 by default. Set OLLAMA_BASE_URL and OLLAMA_MODEL to customize it. Keep this development API on a trusted network; do not expose it publicly.

## Android
Open android/ in Android Studio or build with Gradle. The first Android release is a permission dashboard for camera, microphone, and notifications. Special access such as notification reading and accessibility must be enabled by the user in Android Settings.

## Safety and scope
Permissions are user-initiated and revocable. No silent recording, covert screen capture, credential extraction, or hidden control. Destructive, financial, external, and security-sensitive actions need explicit confirmation. iOS, desktop agents, smart-home control, full automation, and guaranteed background processing are future work—not implemented features in this MVP.
