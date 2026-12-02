"""Reeya's orchestration helpers: project decomposition and safe service diagnostics."""
import json
import os
import time
import secrets
import httpx
from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, Field
from workspace import DEVICES, TASKS, QUEUES, eligible, choose_device

router = APIRouter(prefix="/assistant", tags=["assistant"])
OLLAMA_BASE_URL = os.getenv("OLLAMA_BASE_URL", "http://127.0.0.1:11434").rstrip("/")
OLLAMA_MODEL = os.getenv("OLLAMA_MODEL", "llama3.2:3b")

class PlanRequest(BaseModel):
    goal: str = Field(min_length=8, max_length=6000)
    max_tasks: int = Field(default=4, ge=2, le=8)

@router.get("/capabilities")
async def capabilities():
    return {
        "assistant": "Reeya",
        "features": ["voice-command-input", "project-task-planning", "multi-device-task-routing", "workspace-display", "service-diagnostics"],
        "requires": {"voice": "browser speech recognition permission", "parallel_workers": "multiple connected devices and sufficient local model capacity", "device_control": "separately installed companion and explicit OS permissions"},
        "not_available": ["fictional holograms", "unapproved device control", "silent access to private app data"]
    }

@router.get("/diagnostics")
async def diagnostics():
    now = time.time()
    devices = []
    for device in DEVICES.values():
        devices.append({
            "device_id": device["device_id"],
            "name": device["name"],
            "device_type": device["device_type"],
            "online": now - device["last_seen"] < 25,
            "last_seen_seconds": max(0, int(now - device["last_seen"])),
            "capabilities": device.get("capabilities", [])
        })
    try:
        async with httpx.AsyncClient(timeout=4) as client:
            response = await client.get(OLLAMA_BASE_URL + "/api/tags")
            response.raise_for_status()
            models = [m.get("name") for m in response.json().get("models", [])]
        ai_status = "online"
    except Exception:
        models = []
        ai_status = "offline"
    return {
        "ai_runtime": ai_status,
        "configured_model": OLLAMA_MODEL,
        "available_models": models,
        "connected_devices": sum(1 for d in devices if d["online"]),
        "devices": devices,
        "pending_tasks": sum(1 for t in TASKS.values() if t["status"] in ("queued", "accepted", "running")),
        "checked_at": now
    }

@router.post("/plan")
async def plan_project(body: PlanRequest):
    online = [d for d in DEVICES.values() if time.time() - d["last_seen"] < 25 and eligible(d, "medium", [])]
    if not online:
        raise HTTPException(status_code=409, detail="Connect at least one Reeya screen before distributing a project.")
    system = (
        "You are Reeya's project coordinator. Split the user's goal into practical, independent subtasks "
        "that can be worked on in parallel. Return ONLY valid JSON with this exact shape: "
        '{"tasks":[{"title":"short title","instruction":"clear actionable task"}]}. '
        f"Return between 2 and {body.max_tasks} tasks. Do not claim to browse or access external systems."
    )
    try:
        async with httpx.AsyncClient(timeout=httpx.Timeout(90.0)) as client:
            response = await client.post(OLLAMA_BASE_URL + "/api/chat", json={
                "model": OLLAMA_MODEL,
                "messages": [{"role": "system", "content": system}, {"role": "user", "content": body.goal}],
                "format": "json",
                "stream": False
            })
            response.raise_for_status()
            raw = response.json().get("message", {}).get("content", "")
        parsed = json.loads(raw)
        proposed = parsed.get("tasks", [])
        if not isinstance(proposed, list) or not proposed:
            raise ValueError("No tasks returned")
    except (httpx.HTTPError, ValueError, json.JSONDecodeError) as exc:
        raise HTTPException(status_code=503, detail="Reeya could not create a task plan. Check the local AI model and try again.") from exc

    created = []
    loads = {d["device_id"]: sum(1 for t in TASKS.values() if t["device_id"] == d["device_id"] and t["status"] not in ("completed", "failed")) for d in online}
    for item in proposed[:body.max_tasks]:
        if not isinstance(item, dict) or not item.get("title") or not item.get("instruction"):
            continue
        eligible_devices = [d for d in online if eligible(d, "medium", [])]\n        if not eligible_devices:\n            break\n        device_id = choose_device(eligible_devices)["device_id"]
        task_id = secrets.token_urlsafe(12)
        task = {
            "task_id": task_id,
            "title": str(item["title"])[:180],
            "instruction": str(item["instruction"])[:8000],
            "target_device_id": device_id,
            "device_id": device_id,
            "status": "queued",
            "created_at": time.time(),
            "updated_at": time.time(),
            "result": None
        }
        TASKS[task_id] = task
        QUEUES.setdefault(device_id, []).append(task_id)
        loads[device_id] += 1
        created.append(task)
    if not created:
        raise HTTPException(status_code=502, detail="The AI plan did not contain usable tasks.")
    return {"goal": body.goal, "tasks": created, "assigned_count": len(created), "device_count": len(online)}
