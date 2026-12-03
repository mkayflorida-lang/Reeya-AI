"""Reeya server entry point. AI inference is routed to the configured cloud provider."""
import os
from pathlib import Path
from typing import Literal
from fastapi import FastAPI, HTTPException, Header
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field
from workspace import router as workspace_router
from assistant import router as assistant_router
from memory import router as legacy_memory_router
from realtime import router as realtime_router
from cloud import router as cloud_router, chat as cloud_chat, ChatBody, AI_API_KEY, AI_MODEL, AI_BASE_URL

app = FastAPI(title="Reeya AI Cloud", version="1.0.0")
app.include_router(workspace_router)
app.include_router(assistant_router)
app.include_router(legacy_memory_router)
app.include_router(realtime_router)
app.include_router(cloud_router)
app.add_middleware(
    CORSMiddleware,
    allow_origins=os.getenv("CORS_ORIGINS", "*").split(","),
    allow_credentials=False,
    allow_methods=["GET", "POST", "PUT", "DELETE"],
    allow_headers=["*"],
)

class Message(BaseModel):
    role: Literal["user", "assistant", "system"]
    content: str = Field(min_length=1, max_length=20000)

class ChatRequest(BaseModel):
    messages: list[Message] = Field(min_length=1, max_length=60)

@app.get("/health")
async def health():
    return {
        "ok": True,
        "service": "reeya-cloud",
        "ai_configured": bool(AI_API_KEY),
        "model": AI_MODEL if AI_API_KEY else None,
        "provider_configured": bool(AI_API_KEY and AI_BASE_URL),
    }

@app.get("/models")
async def models():
    if not AI_API_KEY:
        raise HTTPException(status_code=503, detail="Configure AI_API_KEY on the Reeya server.")
    return {"models": [AI_MODEL]}

@app.post("/chat")
async def chat(body: ChatRequest, x_reeya_profile: str | None = Header(default=None)):
    messages = [item.model_dump() for item in body.messages]
    user_messages = [item for item in messages if item["role"] == "user"]
    if not user_messages:
        raise HTTPException(status_code=400, detail="At least one user message is required.")
    last = user_messages[-1]["content"]
    history = [item for item in messages[:-1] if item["role"] in ("user", "assistant")]
    return await cloud_chat(ChatBody(message=last, conversation=history), x_reeya_profile)

WEB_DIR = Path(__file__).resolve().parent.parent / "web"
if WEB_DIR.exists():
    app.mount("/web", StaticFiles(directory=str(WEB_DIR), html=True), name="web")
