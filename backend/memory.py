"""Private, user-controlled companion memory stored in local SQLite."""
import hashlib, os, sqlite3, time, uuid
from pathlib import Path
from fastapi import APIRouter, Header, HTTPException
from pydantic import BaseModel, Field
router = APIRouter(prefix="/memory", tags=["companion-memory"])
DB_PATH = Path(os.getenv("REEYA_MEMORY_DB", str(Path(__file__).resolve().parent / "reeya_memory.sqlite3")))
def profile_digest(key: str | None) -> str:
    if not key or len(key) < 32 or len(key) > 200:
        raise HTTPException(status_code=401, detail="A valid Reeya pairing key is required.")
    return hashlib.sha256(key.encode("utf-8")).hexdigest()
def connect_db():
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    db = sqlite3.connect(DB_PATH, timeout=10); db.row_factory = sqlite3.Row
    db.execute("CREATE TABLE IF NOT EXISTS memories (id TEXT PRIMARY KEY, profile_hash TEXT NOT NULL, category TEXT NOT NULL, content TEXT NOT NULL, created_at REAL NOT NULL, updated_at REAL NOT NULL)")
    db.execute("CREATE INDEX IF NOT EXISTS idx_memories_profile ON memories(profile_hash, created_at)")
    return db
class MemoryCreate(BaseModel):
    content: str = Field(min_length=1, max_length=2000)
    category: str = Field(default="about-me", min_length=1, max_length=40)
@router.get("")
def list_memories(x_reeya_memory_key: str | None = Header(default=None)):
    profile=profile_digest(x_reeya_memory_key)
    with connect_db() as db:
        rows=db.execute("SELECT id,category,content,created_at,updated_at FROM memories WHERE profile_hash=? ORDER BY created_at DESC LIMIT 200",(profile,)).fetchall()
    return {"memories":[dict(row) for row in rows]}
@router.post("")
def save_memory(body: MemoryCreate, x_reeya_memory_key: str | None = Header(default=None)):
    profile=profile_digest(x_reeya_memory_key); content=body.content.strip()
    if not content: raise HTTPException(status_code=400,detail="Memory cannot be empty.")
    now=time.time(); item_id=uuid.uuid4().hex
    with connect_db() as db:
        count=db.execute("SELECT COUNT(*) FROM memories WHERE profile_hash=?",(profile,)).fetchone()[0]
        if count>=200: raise HTTPException(status_code=409,detail="Memory is full. Remove an old item first.")
        db.execute("INSERT INTO memories VALUES(?,?,?,?,?,?)",(item_id,profile,body.category,content,now,now))
    return {"ok":True,"memory":{"id":item_id,"category":body.category,"content":content,"created_at":now}}
@router.delete("/{memory_id}")
def delete_memory(memory_id: str, x_reeya_memory_key: str | None = Header(default=None)):
    profile=profile_digest(x_reeya_memory_key)
    with connect_db() as db: cur=db.execute("DELETE FROM memories WHERE id=? AND profile_hash=?",(memory_id,profile))
    if cur.rowcount==0: raise HTTPException(status_code=404,detail="Memory not found.")
    return {"ok":True}
@router.delete("")
def clear_memories(x_reeya_memory_key: str | None = Header(default=None)):
    profile=profile_digest(x_reeya_memory_key)
    with connect_db() as db: cur=db.execute("DELETE FROM memories WHERE profile_hash=?",(profile,))
    return {"ok":True,"deleted":cur.rowcount}
