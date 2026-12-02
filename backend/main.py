import os
from typing import Literal
import httpx
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

OLLAMA_BASE_URL = os.getenv('OLLAMA_BASE_URL', 'http://127.0.0.1:11434').rstrip('/')
OLLAMA_MODEL = os.getenv('OLLAMA_MODEL', 'llama3.2:3b')
app = FastAPI(title='Reeya AI API', version='0.2.0')
from workspace import router as workspace_router
app.include_router(workspace_router)
from assistant import router as assistant_router
app.include_router(assistant_router)
from memory import router as memory_router
app.include_router(memory_router)
from realtime import router as realtime_router
app.include_router(realtime_router)
from cloud import router as cloud_router
app.include_router(cloud_router)
app.add_middleware(CORSMiddleware, allow_origins=os.getenv('CORS_ORIGINS', '*').split(','), allow_credentials=False, allow_methods=['GET','POST','DELETE'], allow_headers=['*'])

class Message(BaseModel):
    role: Literal['user','assistant','system']
    content: str = Field(min_length=1, max_length=20000)

class ChatRequest(BaseModel):
    messages: list[Message] = Field(min_length=1, max_length=60)
    model: str | None = None

@app.get('/health')
async def health():
    return {'ok': True, 'service': 'reeya-api', 'model': OLLAMA_MODEL}

@app.get('/models')
async def models():
    try:
        async with httpx.AsyncClient(timeout=10) as client:
            response = await client.get(OLLAMA_BASE_URL + '/api/tags')
            response.raise_for_status()
            data = response.json()
        return {'models': [item.get('name') for item in data.get('models', [])]}
    except (httpx.HTTPError, ValueError):
        raise HTTPException(status_code=503, detail='Ollama is unavailable. Start Ollama and pull a model.')

@app.post('/chat')
async def chat(body: ChatRequest):
    messages = [m.model_dump() for m in body.messages]
    if not any(m['role'] == 'user' for m in messages):
        raise HTTPException(status_code=400, detail='At least one user message is required.')
    payload = {'model': body.model or OLLAMA_MODEL, 'messages': messages, 'stream': False}
    try:
        async with httpx.AsyncClient(timeout=httpx.Timeout(180.0)) as client:
            response = await client.post(OLLAMA_BASE_URL + '/api/chat', json=payload)
            response.raise_for_status()
            data = response.json()
        answer = data.get('message', {}).get('content', '').strip()
        if not answer:
            raise HTTPException(status_code=502, detail='The model returned an empty response.')
        return {'reply': answer, 'model': payload['model']}
    except httpx.ConnectError:
        raise HTTPException(status_code=503, detail='Cannot reach Ollama. Start Ollama and make sure the model is installed.')
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail='The model took too long to respond.')
    except httpx.HTTPStatusError as exc:
        raise HTTPException(status_code=502, detail='Ollama error: ' + exc.response.text[:500])
