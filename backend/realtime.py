"""WebSocket relay for shared workspace state and WebRTC signaling. Video stays peer-to-peer."""
import json, hashlib
from collections import defaultdict
from fastapi import APIRouter, WebSocket, WebSocketDisconnect
router=APIRouter(tags=["realtime"])
ROOMS=defaultdict(dict)
SHARED_WINDOWS=defaultdict(dict)
async def broadcast(room,sender,message):
    payload=json.dumps(message)
    for peer_id,socket in list(ROOMS[room].items()):
        if peer_id!=sender:
            try: await socket.send_text(payload)
            except Exception: ROOMS[room].pop(peer_id,None)
@router.websocket("/realtime/{room}/{device_id}")
async def realtime_socket(websocket:WebSocket,room:str,device_id:str):
    if len(room)>80 or len(device_id)>100:
        await websocket.close(code=1008); return
    await websocket.accept()
    scoped_room=None
    peers=None
    try:
        # Authenticate in the first WebSocket message so the profile key is not placed in URL logs.
        raw_auth=await websocket.receive_text()
        auth=json.loads(raw_auth)
        profile_key=auth.get("profile_key","") if isinstance(auth,dict) and auth.get("type")=="auth" else ""
        if not isinstance(profile_key,str) or len(profile_key)<32 or len(profile_key)>200:
            await websocket.close(code=1008); return
        scoped_room=hashlib.sha256(profile_key.encode("utf-8")).hexdigest()+":"+room
        peers=ROOMS[scoped_room]
        existing=list(peers.keys()); peers[device_id]=websocket
        await websocket.send_text(json.dumps({"type":"hello","peers":existing,"windows":list(SHARED_WINDOWS[scoped_room].values())}))
        await broadcast(scoped_room,device_id,{"type":"peer_joined","device_id":device_id})
        while True:
            raw=await websocket.receive_text()
            if len(raw)>2_000_000: continue
            try: message=json.loads(raw)
            except json.JSONDecodeError: continue
            kind=message.get("type")
            if kind=="window_upsert":
                window=message.get("window")
                if isinstance(window,dict) and isinstance(window.get("id"),str):
                    SHARED_WINDOWS[scoped_room][window["id"]]=window
                    await broadcast(scoped_room,device_id,{"type":kind,"window":window})
            elif kind=="window_remove":
                wid=message.get("id")
                if isinstance(wid,str):
                    SHARED_WINDOWS[scoped_room].pop(wid,None)
                    await broadcast(scoped_room,device_id,{"type":kind,"id":wid})
            elif kind in ("offer","answer","ice","sharing","stop_sharing"):
                target=message.get("to"); payload={**message,"from":device_id}
                if target and target in peers:
                    try: await peers[target].send_text(json.dumps(payload))
                    except Exception: peers.pop(target,None)
                else: await broadcast(scoped_room,device_id,payload)
    except (WebSocketDisconnect, json.JSONDecodeError): pass
    finally:
        if peers is not None and peers.get(device_id) is websocket: peers.pop(device_id,None)
        if scoped_room is not None: await broadcast(scoped_room,device_id,{"type":"peer_left","device_id":device_id})
