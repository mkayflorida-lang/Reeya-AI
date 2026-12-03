"""Cloud-powered assistant planning and capability diagnostics."""
import json, time, uuid
from fastapi import APIRouter, Header, HTTPException
from pydantic import BaseModel, Field
from cloud import AI_API_KEY, AI_MODEL, call_model, profile, db

router=APIRouter(prefix="/assistant",tags=["assistant"])

class PlanRequest(BaseModel):
    goal:str=Field(min_length=8,max_length=6000)
    max_tasks:int=Field(default=4,ge=2,le=8)

@router.get("/capabilities")
async def capabilities():
    return {
      "assistant":"Reeya",
      "server_powered":True,
      "available":["cloud-ai-chat","server-memory-context","cloud-projects","file-storage","voice-interface-client","research-mode","coding-mode","creator-mode","planner-mode","vision-mode-when-image-supplied","profile-scoped-device-registry","task-queue"],
      "requires_configuration":["AI_API_KEY for AI inference","TAVILY_API_KEY for live web research","persistent server storage for durable files and memory"],
      "not_yet_available":["always-listening-background-wake-word","native-windows-agent","native-tv-agent","full-remote-device-control","live-device-screen-projection","distributed-device-compute-workers"]
    }

@router.get("/diagnostics")
async def diagnostics(x_reeya_profile:str|None=Header(default=None)):
    p=profile(x_reeya_profile)
    con=db()
    try:
        devices=con.execute("SELECT id,name,device_type,last_seen FROM devices WHERE profile=? ORDER BY name",(p,)).fetchall()
        now=time.time()
        return {
          "ai_runtime":"configured" if AI_API_KEY else "not_configured",
          "configured_model":AI_MODEL if AI_API_KEY else None,
          "connected_devices":sum(1 for d in devices if now-d["last_seen"]<90),
          "devices":[{"device_id":d["id"],"name":d["name"],"device_type":d["device_type"],"online":now-d["last_seen"]<90} for d in devices],
          "pending_tasks":con.execute("SELECT COUNT(*) FROM tasks WHERE profile=? AND status IN ('queued','accepted','running')",(p,)).fetchone()[0]
        }
    finally: con.close()

@router.post("/plan")
async def plan_project(body:PlanRequest,x_reeya_profile:str|None=Header(default=None)):
    p=profile(x_reeya_profile)
    if not AI_API_KEY:
        raise HTTPException(status_code=503,detail="Configure the cloud AI provider before asking Reeya to plan tasks.")
    prompt=("Return ONLY JSON with shape {\\\"tasks\\\":[{\\\"title\\\":\\\"...\\\",\\\"instruction\\\":\\\"...\\\"}]}. "
      f"Create 2 to {body.max_tasks} independent, safe, practical tasks for this goal: {body.goal}")
    raw=await call_model([{"role":"system","content":"You are Reeya's task planner. Do not claim to perform tasks. Return valid JSON only."},{"role":"user","content":prompt}])
    try:
        items=json.loads(raw).get("tasks",[])
    except Exception as exc:
        raise HTTPException(status_code=502,detail="Reeya returned an invalid task plan.") from exc
    if not isinstance(items,list) or not items:
        raise HTTPException(status_code=502,detail="Reeya did not return usable tasks.")
    con=db(); created=[]; now=time.time()
    try:
        for item in items[:body.max_tasks]:
            if not isinstance(item,dict) or not item.get("title") or not item.get("instruction"): continue
            tid=uuid.uuid4().hex
            con.execute("INSERT INTO tasks VALUES(?,?,?,?,?,?,?,?,?)",(tid,p,None,str(item["title"])[:180],str(item["instruction"])[:8000],"queued",None,now,now))
            created.append({"id":tid,"title":str(item["title"])[:180],"instruction":str(item["instruction"])[:8000],"status":"queued"})
        con.commit()
    finally: con.close()
    return {"goal":body.goal,"tasks":created,"assigned_count":len(created),"note":"Tasks are queued in Reeya Cloud. A connected device agent must be installed and authorized to execute them."}
