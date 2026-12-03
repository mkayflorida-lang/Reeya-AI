"""Server-powered Reeya API: chat, memory, projects, files and research.
All user data is scoped to a high-entropy installation profile key. Configure a
persistent Render disk with REEYA_DATA_DIR=/var/data before relying on persistence.
"""
import json, os, sqlite3, time, uuid
from pathlib import Path
from typing import Optional

import httpx
from fastapi import APIRouter, File, Header, HTTPException, UploadFile
from pydantic import BaseModel, Field

router = APIRouter(prefix="/cloud", tags=["Reeya Cloud"])
DATA_DIR = Path(os.getenv("REEYA_DATA_DIR", str(Path(__file__).resolve().parent / "data")))
DB_PATH = DATA_DIR / "reeya_cloud.sqlite3"
UPLOAD_DIR = DATA_DIR / "uploads"
AI_BASE_URL = os.getenv("AI_BASE_URL", "https://generativelanguage.googleapis.com/v1beta/openai").rstrip("/")
AI_API_KEY = os.getenv("AI_API_KEY", "")
AI_MODEL = os.getenv("AI_MODEL", "gemini-3.8-flash")
TAVILY_API_KEY = os.getenv("TAVILY_API_KEY", "")

def profile_id(key: Optional[str]) -> str:
    if not key or len(key) < 32 or len(key) > 200:
        raise HTTPException(status_code=401, detail="Reeya profile key missing or invalid.")
    import hashlib
    return hashlib.sha256(key.encode()).hexdigest()

def db():
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(DB_PATH, timeout=20)
    con.row_factory = sqlite3.Row
    con.execute("PRAGMA journal_mode=WAL")
    con.executescript("""
    CREATE TABLE IF NOT EXISTS memory(
      id TEXT PRIMARY KEY, profile TEXT NOT NULL, category TEXT NOT NULL,
      content TEXT NOT NULL, created REAL NOT NULL);
    CREATE INDEX IF NOT EXISTS memory_profile ON memory(profile, created DESC);
    CREATE TABLE IF NOT EXISTS projects(
      id TEXT PRIMARY KEY, profile TEXT NOT NULL, name TEXT NOT NULL,
      description TEXT NOT NULL DEFAULT '', content TEXT NOT NULL DEFAULT '',
      created REAL NOT NULL, updated REAL NOT NULL);
    CREATE INDEX IF NOT EXISTS projects_profile ON projects(profile, updated DESC);
    CREATE TABLE IF NOT EXISTS files(
      id TEXT PRIMARY KEY, profile TEXT NOT NULL, project_id TEXT,
      filename TEXT NOT NULL, stored_name TEXT NOT NULL, mime TEXT NOT NULL,
      size INTEGER NOT NULL, created REAL NOT NULL);
    CREATE TABLE IF NOT EXISTS devices(
      id TEXT NOT NULL, profile TEXT NOT NULL, name TEXT NOT NULL, device_type TEXT NOT NULL,
      capabilities TEXT NOT NULL, display_mode TEXT NOT NULL, cpu_cores INTEGER,
      memory_gb REAL, battery_percent INTEGER, charging INTEGER,
      last_seen REAL NOT NULL, PRIMARY KEY(id,profile));
    CREATE TABLE IF NOT EXISTS tasks(
      id TEXT PRIMARY KEY, profile TEXT NOT NULL, target_device TEXT, title TEXT NOT NULL,
      instruction TEXT NOT NULL, status TEXT NOT NULL, result TEXT, created REAL NOT NULL, updated REAL NOT NULL);
    CREATE TABLE IF NOT EXISTS chat_messages(
      id TEXT PRIMARY KEY, profile TEXT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, created REAL NOT NULL);
    CREATE INDEX IF NOT EXISTS chat_profile_time ON chat_messages(profile, created DESC);
    """)
    return con

def profile(header: Optional[str]) -> str:
    return profile_id(header)

class ChatBody(BaseModel):
    message: str = Field(min_length=1, max_length=20000)
    conversation: list[dict] = Field(default_factory=list, max_length=40)
    mode: str = Field(default="assistant", pattern="^(assistant|research|coding|creator|planner|vision)$")
    project_id: Optional[str] = None
    image_data_url: Optional[str] = Field(default=None, max_length=12000000)
    save_history: bool = True

class MemoryBody(BaseModel):
    content: str = Field(min_length=1, max_length=3000)
    category: str = Field(default="personal", max_length=60)

class ProjectBody(BaseModel):
    name: str = Field(min_length=1, max_length=120)
    description: str = Field(default="", max_length=2000)
    content: str = Field(default="", max_length=30000)

class DeviceBody(BaseModel):
    device_id: str = Field(min_length=3, max_length=100)
    name: str = Field(min_length=1, max_length=100)
    device_type: str = Field(default="android", max_length=30)
    capabilities: list[str] = Field(default_factory=list, max_length=40)
    display_mode: str = Field(default="workspace", pattern="^(workspace|independent|display)$")
    cpu_cores: int | None = Field(default=None, ge=1, le=512)
    memory_gb: float | None = Field(default=None, ge=0.25, le=2048)
    battery_percent: int | None = Field(default=None, ge=0, le=100)
    charging: bool | None = None

class TaskBody(BaseModel):
    title: str = Field(min_length=1, max_length=180)
    instruction: str = Field(min_length=1, max_length=8000)
    target_device: str | None = None

def system_prompt(memories, project, mode):
    memory_text = "\n".join("- " + m["content"] for m in memories) or "No saved memories yet."
    project_text = (project or {}).get("content", "")
    project_name = (project or {}).get("name", "")
    role = {
      "assistant": "You are Reeya, the user's capable, warm, direct personal AI assistant. Reason carefully, be honest about limitations, and never claim an action happened unless a tool confirms it.",
      "research": "You are Reeya in research mode. Separate verified facts from uncertainty, cite URLs supplied by research tools, and never invent sources.",
      "coding": "You are Reeya in engineering mode. Produce correct, secure, maintainable code and explain assumptions and tests.",
      "creator": "You are Reeya in creator studio mode. Help create scripts, concepts, captions, titles and production plans.",
      "planner": "You are Reeya in planning mode. Break goals into practical steps, dependencies and checkpoints.",
      "vision": "You are Reeya in vision mode. Describe only what is actually visible in supplied images and distinguish uncertainty."
    }[mode]
    return (role + "\nUse the following saved user memory when relevant; do not invent additional memories.\n"
      + "SAVED MEMORY:\n" + memory_text + "\nCURRENT PROJECT: " + project_name
      + "\nPROJECT CONTEXT:\n" + project_text[:12000])

async def call_model(messages):
    if not AI_API_KEY:
        raise HTTPException(status_code=503, detail="AI provider is not configured. Add AI_API_KEY and AI_MODEL to the Reeya server environment.")
    url = AI_BASE_URL + "/chat/completions"
    try:
        async with httpx.AsyncClient(timeout=httpx.Timeout(150.0)) as client:
            response = await client.post(url, headers={"Authorization": "Bearer " + AI_API_KEY},
                json={"model": AI_MODEL, "messages": messages, "temperature": 0.65})
            response.raise_for_status()
            data = response.json()
        answer = data["choices"][0]["message"]["content"]
        if isinstance(answer, list):
            answer = "\n".join(x.get("text", "") for x in answer if isinstance(x, dict))
        if not answer or not str(answer).strip():
            raise ValueError("Empty model response")
        return str(answer).strip()
    except httpx.HTTPStatusError as exc:
        detail = exc.response.text[:800]
        raise HTTPException(status_code=502, detail="AI provider error: " + detail) from exc
    except (httpx.HTTPError, KeyError, ValueError) as exc:
        raise HTTPException(status_code=502, detail="Could not get a response from the configured AI provider.") from exc


@router.post("/devices/register")
def register_device(body:DeviceBody,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); now=time.time(); con=db()
    try:
        con.execute("""INSERT INTO devices(id,profile,name,device_type,capabilities,display_mode,cpu_cores,memory_gb,battery_percent,charging,last_seen)
          VALUES(?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(id,profile) DO UPDATE SET
          name=excluded.name,device_type=excluded.device_type,capabilities=excluded.capabilities,
          display_mode=excluded.display_mode,cpu_cores=excluded.cpu_cores,memory_gb=excluded.memory_gb,
          battery_percent=excluded.battery_percent,charging=excluded.charging,last_seen=excluded.last_seen""",
          (body.device_id,p,body.name,body.device_type,json.dumps(body.capabilities),body.display_mode,
           body.cpu_cores,body.memory_gb,body.battery_percent,int(body.charging) if body.charging is not None else None,now))
        con.commit()
        return {"ok":True,"device":{"device_id":body.device_id,"name":body.name,"device_type":body.device_type,"online":True,"last_seen":now}}
    finally: con.close()

@router.get("/devices")
def cloud_devices(x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); now=time.time(); con=db()
    try:
        rows=con.execute("SELECT * FROM devices WHERE profile=? ORDER BY name",(p,)).fetchall()
        result=[]
        for r in rows:
            item=dict(r); item["capabilities"]=json.loads(item["capabilities"])
            item["online"]=now-item["last_seen"]<90
            item["charging"]=bool(item["charging"]) if item["charging"] is not None else None
            result.append(item)
        return {"devices":result,"online_devices":sum(1 for d in result if d["online"])}
    finally: con.close()

@router.post("/devices/heartbeat/{device_id}")
def device_heartbeat(device_id:str,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        cur=con.execute("UPDATE devices SET last_seen=? WHERE id=? AND profile=?",(time.time(),device_id,p)); con.commit()
        if not cur.rowcount: raise HTTPException(status_code=404,detail="Device is not registered to this Reeya profile.")
        return {"ok":True}
    finally: con.close()

@router.delete("/devices/{device_id}")
def remove_device(device_id:str,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        cur=con.execute("DELETE FROM devices WHERE id=? AND profile=?",(device_id,p)); con.commit()
        if not cur.rowcount: raise HTTPException(status_code=404,detail="Device not found.")
        return {"ok":True}
    finally: con.close()

@router.post("/tasks")
def create_cloud_task(body:TaskBody,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); now=time.time(); tid=uuid.uuid4().hex; con=db()
    try:
        if body.target_device and not con.execute("SELECT 1 FROM devices WHERE id=? AND profile=?",(body.target_device,p)).fetchone():
            raise HTTPException(status_code=404,detail="Target device is not paired.")
        con.execute("INSERT INTO tasks VALUES(?,?,?,?,?,?,?,?,?)",
          (tid,p,body.target_device,body.title,body.instruction,"queued",None,now,now)); con.commit()
        return {"ok":True,"task_id":tid,"status":"queued"}
    finally: con.close()

@router.get("/tasks")
def list_cloud_tasks(x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try: return {"tasks":[dict(r) for r in con.execute("SELECT * FROM tasks WHERE profile=? ORDER BY created DESC LIMIT 100",(p,)).fetchall()]}
    finally: con.close()

@router.get("/tasks/next/{device_id}")
def next_cloud_tasks(device_id:str,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        if not con.execute("SELECT 1 FROM devices WHERE id=? AND profile=?",(device_id,p)).fetchone():
            raise HTTPException(status_code=404,detail="Device is not paired.")
        rows=con.execute("SELECT * FROM tasks WHERE profile=? AND status='queued' AND (target_device IS NULL OR target_device=?) ORDER BY created LIMIT 3",(p,device_id)).fetchall()
        now=time.time()
        for r in rows: con.execute("UPDATE tasks SET status='accepted',updated=? WHERE id=?",(now,r["id"]))
        con.commit()
        return {"tasks":[dict(r) for r in rows]}
    finally: con.close()

@router.post("/tasks/{task_id}/result")
def update_cloud_task(task_id:str,body:dict,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); status=str(body.get("status","completed"))
    if status not in ("running","completed","failed","paused"): raise HTTPException(status_code=400,detail="Invalid task status.")
    result=str(body.get("result",""))[:12000]; con=db()
    try:
        cur=con.execute("UPDATE tasks SET status=?,result=?,updated=? WHERE id=? AND profile=?",(status,result,time.time(),task_id,p)); con.commit()
        if not cur.rowcount: raise HTTPException(status_code=404,detail="Task not found.")
        return {"ok":True}
    finally: con.close()

@router.get("/status")
def cloud_status():
    return {"service":"reeya-cloud","ai_configured":bool(AI_API_KEY),
      "ai_model":AI_MODEL if AI_API_KEY else None,"ai_provider_base":AI_BASE_URL if AI_API_KEY else None,
      "research_configured":bool(TAVILY_API_KEY),"storage_path":str(DATA_DIR),
      "persistent_storage_requires":"Attach a persistent Render disk and set REEYA_DATA_DIR=/var/data."}

@router.post("/chat")
async def chat(body: ChatBody, x_reeya_profile: Optional[str] = Header(default=None)):
    p = profile(x_reeya_profile)
    con = db()
    try:
        memories = [dict(r) for r in con.execute(
          "SELECT category,content FROM memory WHERE profile=? ORDER BY created DESC LIMIT 30",(p,)).fetchall()]
        project = None
        if body.project_id:
            row = con.execute("SELECT name,content FROM projects WHERE id=? AND profile=?",(body.project_id,p)).fetchone()
            if row: project = dict(row)
        context = [{"role":"system","content":system_prompt(memories,project,body.mode)}]
        if body.mode == "research":
            if not TAVILY_API_KEY:
                raise HTTPException(status_code=503, detail="Live research is not configured. Add TAVILY_API_KEY to Reeya server settings.")
            try:
                async with httpx.AsyncClient(timeout=30) as research_client:
                    research_response = await research_client.post(
                        "https://api.tavily.com/search",
                        json={"api_key":TAVILY_API_KEY,"query":body.message,"search_depth":"advanced","max_results":8})
                    research_response.raise_for_status()
                    research_data = research_response.json()
                sources = research_data.get("results",[])
                source_context = "\\n".join(
                    f"Source: {item.get('title','Untitled')}\\nURL: {item.get('url','')}\\nExtract: {item.get('content','')}"
                    for item in sources)
                context.append({"role":"system","content":"Use these live search results as evidence. Cite their exact URLs in your answer. If sources disagree, explain that.\\n"+source_context})
            except httpx.HTTPError as exc:
                raise HTTPException(status_code=502,detail="Live research provider request failed.") from exc
        # Server-side history survives app restarts and device changes.
        if body.save_history:
            previous = con.execute(
              "SELECT role,content FROM chat_messages WHERE profile=? ORDER BY created DESC LIMIT 30",(p,)).fetchall()
            for item in reversed(previous):
                if item["role"] in ("user","assistant"):
                    context.append({"role":item["role"],"content":item["content"][:20000]})
        user_content = body.message
        if body.image_data_url:
            user_content = [{"type":"text","text":body.message},
              {"type":"image_url","image_url":{"url":body.image_data_url}}]
        context.append({"role":"user","content":user_content})
        answer = await call_model(context)
        if body.save_history:
            now=time.time()
            con.execute("INSERT INTO chat_messages VALUES(?,?,?,?,?)",(uuid.uuid4().hex,p,"user",body.message,now))
            con.execute("INSERT INTO chat_messages VALUES(?,?,?,?,?)",(uuid.uuid4().hex,p,"assistant",answer,now+0.000001))
            con.commit()
        return {"reply":answer,"model":AI_MODEL,"mode":body.mode}
    finally:
        con.close()

@router.get("/chat/history")
def chat_history(x_reeya_profile: Optional[str] = Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        rows=con.execute("SELECT role,content,created FROM chat_messages WHERE profile=? ORDER BY created DESC LIMIT 100",(p,)).fetchall()
        return {"messages":[dict(r) for r in reversed(rows)]}
    finally: con.close()

@router.delete("/chat/history")
def clear_chat_history(x_reeya_profile: Optional[str] = Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        cur=con.execute("DELETE FROM chat_messages WHERE profile=?",(p,)); con.commit()
        return {"ok":True,"deleted":cur.rowcount}
    finally: con.close()

@router.get("/memory")
def list_memory(x_reeya_profile: Optional[str] = Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try: return {"memories":[dict(r) for r in con.execute(
      "SELECT id,category,content,created FROM memory WHERE profile=? ORDER BY created DESC LIMIT 300",(p,)).fetchall()]}
    finally: con.close()

@router.post("/memory")
def save_memory(body: MemoryBody, x_reeya_profile: Optional[str] = Header(default=None)):
    p=profile(x_reeya_profile); item=uuid.uuid4().hex; con=db()
    try:
        count=con.execute("SELECT COUNT(*) FROM memory WHERE profile=?",(p,)).fetchone()[0]
        if count>=300: raise HTTPException(status_code=409,detail="Memory limit reached. Delete an old memory first.")
        con.execute("INSERT INTO memory VALUES(?,?,?,?,?)",(item,p,body.category,body.content.strip(),time.time()))
        con.commit()
        return {"ok":True,"memory":{"id":item,"category":body.category,"content":body.content.strip()}}
    finally: con.close()

@router.delete("/memory")
def clear_memory(x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        cur=con.execute("DELETE FROM memory WHERE profile=?",(p,)); con.commit()
        return {"ok":True,"deleted":cur.rowcount}
    finally: con.close()

@router.delete("/memory/{item_id}")
def delete_memory(item_id:str,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        cur=con.execute("DELETE FROM memory WHERE id=? AND profile=?",(item_id,p)); con.commit()
        if not cur.rowcount: raise HTTPException(status_code=404,detail="Memory not found.")
        return {"ok":True}
    finally: con.close()

@router.get("/projects")
def list_projects(x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try: return {"projects":[dict(r) for r in con.execute(
      "SELECT id,name,description,content,created,updated FROM projects WHERE profile=? ORDER BY updated DESC",(p,)).fetchall()]}
    finally: con.close()

@router.post("/projects")
def create_project(body:ProjectBody,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); pid=uuid.uuid4().hex; now=time.time(); con=db()
    try:
        con.execute("INSERT INTO projects(id,profile,name,description,content,created,updated) VALUES(?,?,?,?,?,?,?)",
          (pid,p,body.name.strip(),body.description,body.content,now,now)); con.commit()
        return {"ok":True,"project":{"id":pid,"name":body.name,"description":body.description,"content":body.content}}
    finally: con.close()

@router.put("/projects/{project_id}")
def update_project(project_id:str,body:ProjectBody,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        cur=con.execute("UPDATE projects SET name=?,description=?,content=?,updated=? WHERE id=? AND profile=?",
          (body.name.strip(),body.description,body.content,time.time(),project_id,p)); con.commit()
        if not cur.rowcount: raise HTTPException(status_code=404,detail="Project not found.")
        return {"ok":True}
    finally: con.close()

@router.delete("/projects/{project_id}")
def delete_project(project_id:str,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        con.execute("DELETE FROM files WHERE project_id=? AND profile=?",(project_id,p))
        cur=con.execute("DELETE FROM projects WHERE id=? AND profile=?",(project_id,p)); con.commit()
        if not cur.rowcount: raise HTTPException(status_code=404,detail="Project not found.")
        return {"ok":True}
    finally: con.close()

@router.post("/files")
async def upload_file(file:UploadFile=File(...),project_id:Optional[str]=None,
                      x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile)
    safe_name=Path(file.filename or "upload.bin").name[:180]
    content=await file.read(25*1024*1024+1)
    if len(content)>25*1024*1024: raise HTTPException(status_code=413,detail="Files are limited to 25 MB.")
    con=db()
    try:
        if project_id and not con.execute("SELECT 1 FROM projects WHERE id=? AND profile=?",(project_id,p)).fetchone():
            raise HTTPException(status_code=404,detail="Project not found.")
        UPLOAD_DIR.mkdir(parents=True,exist_ok=True)
        fid=uuid.uuid4().hex; stored=fid+"_"+safe_name
        (UPLOAD_DIR/stored).write_bytes(content)
        con.execute("INSERT INTO files VALUES(?,?,?,?,?,?,?,?)",
          (fid,p,project_id,safe_name,stored,file.content_type or "application/octet-stream",len(content),time.time()))
        con.commit()
        return {"ok":True,"file":{"id":fid,"filename":safe_name,"mime":file.content_type,"size":len(content),"project_id":project_id}}
    finally:
        con.close(); await file.close()

@router.get("/files")
def list_files(project_id:Optional[str]=None,x_reeya_profile:Optional[str]=Header(default=None)):
    p=profile(x_reeya_profile); con=db()
    try:
        sql="SELECT id,project_id,filename,mime,size,created FROM files WHERE profile=?"
        args=[p]
        if project_id: sql+=" AND project_id=?"; args.append(project_id)
        return {"files":[dict(r) for r in con.execute(sql+" ORDER BY created DESC",args).fetchall()]}
    finally: con.close()

@router.get("/files/{file_id}/download")
def download_file(file_id:str,x_reeya_profile:Optional[str]=Header(default=None)):
    from fastapi.responses import FileResponse
    p=profile(x_reeya_profile); con=db()
    try:
        row=con.execute("SELECT filename,stored_name,mime FROM files WHERE id=? AND profile=?",(file_id,p)).fetchone()
        if not row: raise HTTPException(status_code=404,detail="File not found.")
        path=UPLOAD_DIR/row["stored_name"]
        if not path.exists(): raise HTTPException(status_code=410,detail="File storage is unavailable. Check the server's persistent disk.")
        return FileResponse(path,media_type=row["mime"],filename=row["filename"])
    finally: con.close()

@router.post("/research")
async def research(body:dict,x_reeya_profile:Optional[str]=Header(default=None)):
    profile(x_reeya_profile)
    query=str(body.get("query","")).strip()[:1000]
    if not query: raise HTTPException(status_code=400,detail="Research query is required.")
    if not TAVILY_API_KEY: raise HTTPException(status_code=503,detail="Web research is not configured. Add TAVILY_API_KEY to the server environment.")
    try:
        async with httpx.AsyncClient(timeout=30) as client:
            res=await client.post("https://api.tavily.com/search",json={"api_key":TAVILY_API_KEY,"query":query,"search_depth":"advanced","max_results":8})
            res.raise_for_status(); data=res.json()
        return {"query":query,"results":[{"title":x.get("title"),"url":x.get("url"),"content":x.get("content")} for x in data.get("results",[])]}
    except httpx.HTTPError as exc:
        raise HTTPException(status_code=502,detail="Research provider request failed.") from exc
