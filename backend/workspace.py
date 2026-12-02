"""Resource-aware device pool and task scheduler for Reeya.

This schedules independent work across connected Reeya clients. It does not merge
physical RAM/CPU into one address space; clients execute only work their local agent supports.
"""
import os, secrets, time
from typing import Any
from fastapi import APIRouter, Header, HTTPException
from pydantic import BaseModel, Field

router=APIRouter(prefix="/workspace",tags=["workspace"])
DEVICES:dict[str,dict[str,Any]]={}
TASKS:dict[str,dict[str,Any]]={}
QUEUES:dict[str,list[str]]={}
TOKEN=os.getenv("REEYA_WORKSPACE_TOKEN","")

def authorize(authorization:str|None):
    if TOKEN and authorization!=f"Bearer {TOKEN}":
        raise HTTPException(status_code=401,detail="Workspace pairing token required.")

class DeviceRegistration(BaseModel):
    device_id:str=Field(min_length=3,max_length=100)
    name:str=Field(min_length=1,max_length=100)
    device_type:str=Field(default="browser",max_length=30)
    capabilities:list[str]=Field(default_factory=list,max_length=30)
    display_mode:str=Field(default="workspace",pattern="^(workspace|independent|display)$")
    cpu_cores:int|None=Field(default=None,ge=1,le=512)
    memory_gb:float|None=Field(default=None,ge=0.25,le=2048)
    available_memory_gb:float|None=Field(default=None,ge=0,le=2048)
    battery_percent:int|None=Field(default=None,ge=0,le=100)
    charging:bool|None=None
    max_concurrent_tasks:int=Field(default=1,ge=1,le=32)
    allow_heavy_tasks:bool=False

class Telemetry(BaseModel):
    cpu_cores:int|None=Field(default=None,ge=1,le=512)
    memory_gb:float|None=Field(default=None,ge=0.25,le=2048)
    battery_percent:int|None=Field(default=None,ge=0,le=100)
    charging:bool|None=None
    max_concurrent_tasks:int|None=Field(default=None,ge=1,le=32)
    allow_heavy_tasks:bool|None=None
    thermal_state:str|None=Field(default=None,pattern="^(nominal|fair|serious|critical|unknown)$")
    online:bool=True

class TaskCreate(BaseModel):
    title:str=Field(min_length=1,max_length=180)
    instruction:str=Field(min_length=1,max_length=8000)
    target_device_id:str|None=None
    workload:str=Field(default="medium",pattern="^(light|medium|heavy)$")
    required_capabilities:list[str]=Field(default_factory=list,max_length=20)

class TaskUpdate(BaseModel):
    status:str=Field(pattern="^(accepted|running|completed|failed|paused)$")
    result:str|None=Field(default=None,max_length=12000)

def active_count(device_id):
    return sum(1 for t in TASKS.values() if t["device_id"]==device_id and t["status"] in ("queued","accepted","running"))

def eligible(device,workload,required):
    if not device.get("online",False): return False
    if active_count(device["device_id"])>=device.get("max_concurrent_tasks",1): return False
    if not set(required).issubset(set(device.get("capabilities",[]))): return False
    if workload=="heavy":
        if not device.get("allow_heavy_tasks"): return False
        if (device.get("memory_gb") or 0)<8 or (device.get("available_memory_gb") or 0)<2 or (device.get("cpu_cores") or 0)<6: return False
        if device.get("battery_percent") is not None and device["battery_percent"]<40 and not device.get("charging"): return False
        if device.get("thermal_state") in ("serious","critical"): return False
    if workload=="medium" and device.get("battery_percent") is not None and device["battery_percent"]<15 and not device.get("charging"): return False
    return True

def choose_device(candidates):
    def score(d):
        count=active_count(d["device_id"])
        capacity=max(1,d.get("max_concurrent_tasks",1))
        # Favor spare capacity and larger memory/CPU; lightly penalize battery use.
        power=(d.get("cpu_cores") or 2)*0.25+(d.get("memory_gb") or 2)*0.15
        battery_penalty=1.5 if d.get("battery_percent") is not None and d["battery_percent"]<25 and not d.get("charging") else 0
        return (count/capacity)-min(power,4)*0.03+battery_penalty
    return min(candidates,key=score)

@router.post("/register")
async def register(body:DeviceRegistration,authorization:str|None=Header(default=None)):
    authorize(authorization); now=time.time(); previous=DEVICES.get(body.device_id,{})
    DEVICES[body.device_id]={**previous,**body.model_dump(),"online":True,"last_seen":now}
    QUEUES.setdefault(body.device_id,[])
    return {"ok":True,"device":DEVICES[body.device_id]}

@router.post("/telemetry/{device_id}")
async def telemetry(device_id:str,body:Telemetry,authorization:str|None=Header(default=None)):
    authorize(authorization)
    if device_id not in DEVICES: raise HTTPException(status_code=404,detail="Device is not paired.")
    update=body.model_dump(exclude_none=True)
    DEVICES[device_id].update(update,last_seen=time.time(),online=True)
    return {"ok":True,"device":DEVICES[device_id]}

@router.post("/heartbeat/{device_id}")
async def heartbeat(device_id:str,authorization:str|None=Header(default=None)):
    authorize(authorization)
    if device_id not in DEVICES: raise HTTPException(status_code=404,detail="Device is not paired in this workspace.")
    DEVICES[device_id]["last_seen"]=time.time(); DEVICES[device_id]["online"]=True
    return {"ok":True}

@router.get("/devices")
async def devices(authorization:str|None=Header(default=None)):
    authorize(authorization); now=time.time(); result=[]
    for item in DEVICES.values():
        item["online"]=now-item["last_seen"]<25
        item["active_tasks"]=active_count(item["device_id"])
        result.append(item)
    return {"devices":result}

@router.get("/pool")
async def pool(authorization:str|None=Header(default=None)):
    authorize(authorization); now=time.time(); devices=[]
    for d in DEVICES.values():
        online=now-d["last_seen"]<25
        devices.append({"device_id":d["device_id"],"name":d["name"],"online":online,"cpu_cores":d.get("cpu_cores"),"memory_gb":d.get("memory_gb"),"available_memory_gb":d.get("available_memory_gb"),"battery_percent":d.get("battery_percent"),"charging":d.get("charging"),"thermal_state":d.get("thermal_state","unknown"),"active_tasks":active_count(d["device_id"]),"max_concurrent_tasks":d.get("max_concurrent_tasks",1),"allow_heavy_tasks":d.get("allow_heavy_tasks",False)})
    online=[d for d in devices if d["online"]]
    return {"devices":devices,"online_devices":len(online),"active_tasks":sum(d["active_tasks"] for d in online),"available_slots":sum(max(0,d["max_concurrent_tasks"]-d["active_tasks"]) for d in online),"pool_mode":"distributed task execution","note":"Physical memory and CPU are not merged; independent jobs are scheduled to participating devices."}

@router.post("/tasks")
async def create_task(body:TaskCreate,authorization:str|None=Header(default=None)):
    authorize(authorization); now=time.time()
    candidates=[d for d in DEVICES.values() if now-d["last_seen"]<25]
    if body.target_device_id: candidates=[d for d in candidates if d["device_id"]==body.target_device_id]
    candidates=[d for d in candidates if eligible(d,body.workload,body.required_capabilities)]
    if not candidates:
        raise HTTPException(status_code=409,detail="No connected device currently meets this task's workload, battery and capacity requirements. Connect another device or lower the workload.")
    device=choose_device(candidates); task_id=secrets.token_urlsafe(12)
    task={"task_id":task_id,**body.model_dump(),"device_id":device["device_id"],"status":"queued","created_at":now,"updated_at":now,"result":None}
    TASKS[task_id]=task; QUEUES.setdefault(device["device_id"],[]).append(task_id)
    return {"task":task,"scheduled_device":device["name"]}

@router.get("/tasks")
async def list_tasks(authorization:str|None=Header(default=None)):
    authorize(authorization); return {"tasks":sorted(TASKS.values(),key=lambda t:t["created_at"],reverse=True)}

@router.get("/tasks/next/{device_id}")
async def next_tasks(device_id:str,authorization:str|None=Header(default=None)):
    authorize(authorization)
    if device_id not in DEVICES: raise HTTPException(status_code=404,detail="Unknown device.")
    ids=QUEUES.setdefault(device_id,[])
    busy=sum(1 for t in TASKS.values() if t["device_id"]==device_id and t["status"] in ("accepted","running"))
    available=max(0,DEVICES[device_id].get("max_concurrent_tasks",1)-busy)
    pending=[TASKS[i] for i in ids if i in TASKS and TASKS[i]["status"]=="queued"][:available]
    for task in pending: task["status"]="accepted"; task["updated_at"]=time.time()
    return {"tasks":pending}

@router.patch("/tasks/{task_id}")
async def update_task(task_id:str,body:TaskUpdate,authorization:str|None=Header(default=None)):
    authorize(authorization)
    if task_id not in TASKS: raise HTTPException(status_code=404,detail="Task not found.")
    TASKS[task_id].update(body.model_dump(),updated_at=time.time())
    return {"task":TASKS[task_id]}
