"""Local-first task and device coordination for Reeya's multiscreen workspace.

This first implementation uses in-memory state and polling. Use a persistent database,
authenticated pairing, TLS, and a message broker before exposing it beyond a trusted LAN.
"""
import os
import secrets
import time
from typing import Any
from fastapi import APIRouter, Header, HTTPException
from pydantic import BaseModel, Field

router = APIRouter(prefix="/workspace", tags=["workspace"])
DEVICES: dict[str, dict[str, Any]] = {}
TASKS: dict[str, dict[str, Any]] = {}
QUEUES: dict[str, list[str]] = {}
TOKEN = os.getenv("REEYA_WORKSPACE_TOKEN", "")

def authorize(authorization: str | None):
    if TOKEN and authorization != f"Bearer {TOKEN}":
        raise HTTPException(status_code=401, detail="Workspace pairing token required.")

class DeviceRegistration(BaseModel):
    device_id: str = Field(min_length=3, max_length=100)
    name: str = Field(min_length=1, max_length=100)
    device_type: str = Field(default="browser", max_length=30)
    capabilities: list[str] = Field(default_factory=list, max_length=30)
    display_mode: str = Field(default="workspace", pattern="^(workspace|independent|display)$")

class TaskCreate(BaseModel):
    title: str = Field(min_length=1, max_length=180)
    instruction: str = Field(min_length=1, max_length=8000)
    target_device_id: str | None = None

class TaskUpdate(BaseModel):
    status: str = Field(pattern="^(accepted|running|completed|failed|paused)$")
    result: str | None = Field(default=None, max_length=12000)

@router.post("/register")
async def register(body: DeviceRegistration, authorization: str | None = Header(default=None)):
    authorize(authorization)
    now = time.time()
    previous = DEVICES.get(body.device_id, {})
    DEVICES[body.device_id] = {**previous, **body.model_dump(), "online": True, "last_seen": now}
    QUEUES.setdefault(body.device_id, [])
    return {"ok": True, "device": DEVICES[body.device_id]}

@router.post("/heartbeat/{device_id}")
async def heartbeat(device_id: str, authorization: str | None = Header(default=None)):
    authorize(authorization)
    if device_id not in DEVICES:
        raise HTTPException(status_code=404, detail="Device is not paired in this workspace.")
    DEVICES[device_id]["last_seen"] = time.time()
    DEVICES[device_id]["online"] = True
    return {"ok": True}

@router.get("/devices")
async def devices(authorization: str | None = Header(default=None)):
    authorize(authorization)
    now = time.time()
    result = []
    for item in DEVICES.values():
        item["online"] = now - item["last_seen"] < 25
        result.append(item)
    return {"devices": result}

@router.post("/tasks")
async def create_task(body: TaskCreate, authorization: str | None = Header(default=None)):
    authorize(authorization)
    now = time.time()
    candidates = [d for d in DEVICES.values() if now - d["last_seen"] < 25]
    if body.target_device_id:
        candidates = [d for d in candidates if d["device_id"] == body.target_device_id]
    if not candidates:
        raise HTTPException(status_code=409, detail="No matching device is online. Open Reeya Workspace on that screen first.")
    # Prefer the least-loaded device when no target was specified.
    device = min(candidates, key=lambda d: sum(1 for t in TASKS.values() if t["device_id"] == d["device_id"] and t["status"] not in ("completed", "failed")))
    task_id = secrets.token_urlsafe(12)
    task = {"task_id": task_id, **body.model_dump(), "device_id": device["device_id"], "status": "queued", "created_at": now, "updated_at": now, "result": None}
    TASKS[task_id] = task
    QUEUES.setdefault(device["device_id"], []).append(task_id)
    return {"task": task}

@router.get("/tasks")
async def list_tasks(authorization: str | None = Header(default=None)):
    authorize(authorization)
    return {"tasks": sorted(TASKS.values(), key=lambda t: t["created_at"], reverse=True)}

@router.get("/tasks/next/{device_id}")
async def next_tasks(device_id: str, authorization: str | None = Header(default=None)):
    authorize(authorization)
    if device_id not in DEVICES:
        raise HTTPException(status_code=404, detail="Unknown device.")
    ids = QUEUES.setdefault(device_id, [])
    pending = [TASKS[i] for i in ids if i in TASKS and TASKS[i]["status"] == "queued"]
    for task in pending:
        task["status"] = "accepted"
        task["updated_at"] = time.time()
    return {"tasks": pending[:5]}

@router.patch("/tasks/{task_id}")
async def update_task(task_id: str, body: TaskUpdate, authorization: str | None = Header(default=None)):
    authorize(authorization)
    if task_id not in TASKS:
        raise HTTPException(status_code=404, detail="Task not found.")
    TASKS[task_id].update(body.model_dump(), updated_at=time.time())
    return {"task": TASKS[task_id]}
