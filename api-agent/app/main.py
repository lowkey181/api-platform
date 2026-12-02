import asyncio
import json
import logging
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from fastapi import FastAPI, Header, HTTPException
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, Field

from .agent import approve_task, reject_approval, run_agent
from .env_util import int_env
from .identity import resolve_user
from .logging_setup import configure_logging
from .task_store import (create_conversation, get_conversation, get_task, list_conversations,
                         archive_conversation, delete_conversation, list_messages, list_tasks,
                         count_tasks_since, fail_task_if_running, metrics, rename_conversation)
from .tools import execute_tool

configure_logging()
logger = logging.getLogger(__name__)

app = FastAPI(title="API Agent")


class ToolRequest(BaseModel):
    tool_name: str
    arguments: dict = {}


class AgentRequest(BaseModel):
    goal: str = Field(max_length=4000)
    conversation_id: str | None = None


class ConversationRequest(BaseModel):
    title: str = "新会话"


class ConversationArchiveRequest(BaseModel):
    archived: bool = True


async def current_user(authorization: str | None):
    try:
        return await resolve_user(authorization)
    except PermissionError as error:
        raise HTTPException(status_code=401, detail=str(error))


def enforce_daily_limit(user):
    if user.get("is_admin"):
        return
    limit = int_env("AGENT_DAILY_TASK_LIMIT", 100)
    if limit <= 0:
        return
    now = _shanghai_now()
    day_start = now.replace(hour=0, minute=0, second=0, microsecond=0).astimezone(timezone.utc).replace(tzinfo=None)
    used = count_tasks_since(user["id"], day_start)
    if used >= limit:
        raise HTTPException(status_code=429, detail=f"已达到每日 Agent 调用上限（{limit} 次）")


def _shanghai_now():
    """获取上海当前时间；Windows 精简 Python 未安装 tzdata 时使用 UTC+8。"""
    try:
        return datetime.now(ZoneInfo("Asia/Shanghai"))
    except ZoneInfoNotFoundError:
        return datetime.now(timezone(timedelta(hours=8)))


@app.get("/health")
def health():
    return {"status": "ok"}


@app.post("/agent/conversations")
async def create_agent_conversation(request: ConversationRequest,
                                    authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    conversation_id = create_conversation(user["id"], request.title)
    return {"data": {"id": conversation_id, "title": request.title or "新会话"}}


@app.get("/agent/conversations")
async def agent_conversations(query: str = "", include_archived: bool = False,
                              authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    return {"data": list_conversations(user["id"], query, include_archived)}


@app.get("/agent/conversations/{conversation_id}/messages")
async def agent_conversation_messages(conversation_id: str,
                                      authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    if not get_conversation(user["id"], conversation_id):
        raise HTTPException(status_code=404, detail="会话不存在")
    return {"data": list_messages(user["id"], conversation_id, 100)}


@app.put("/agent/conversations/{conversation_id}")
async def rename_agent_conversation(conversation_id: str, request: ConversationRequest,
                                    authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    title = request.title.strip() or "新会话"
    if not rename_conversation(user["id"], conversation_id, title):
        raise HTTPException(status_code=404, detail="会话不存在")
    return {"data": {"id": conversation_id, "title": title}}


@app.patch("/agent/conversations/{conversation_id}/archive")
async def archive_agent_conversation(conversation_id: str, request: ConversationArchiveRequest,
                                     authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    if not archive_conversation(user["id"], conversation_id, request.archived):
        raise HTTPException(status_code=404, detail="会话不存在")
    conversation = get_conversation(user["id"], conversation_id)
    return {"data": conversation}


@app.delete("/agent/conversations/{conversation_id}")
async def delete_agent_conversation(conversation_id: str,
                                    authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    if not delete_conversation(user["id"], conversation_id):
        raise HTTPException(status_code=404, detail="会话不存在")
    return {"data": {"id": conversation_id, "deleted": True}}


@app.post("/tool/run")
async def run_tool(request: ToolRequest, authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    if not user.get("is_admin"):
        raise HTTPException(status_code=403, detail="Tool 调试接口仅限管理员使用，请通过 Agent 任务调用工具")
    return {"tool": request.tool_name, "result": await execute_tool(request.tool_name, request.arguments, user_context=user, authorization=authorization)}


@app.post("/agent/run", deprecated=True)
async def run_agent_api(request: AgentRequest, authorization: str | None = Header(default=None)):
    """同步执行（已不推荐）：长任务会一直占用连接，前端应使用 /agent/run/stream。"""
    user = await current_user(authorization)
    enforce_daily_limit(user)
    conversation_id = request.conversation_id
    if conversation_id and not get_conversation(user["id"], conversation_id):
        raise HTTPException(status_code=404, detail="会话不存在")
    if not conversation_id:
        conversation_id = create_conversation(user["id"], request.goal[:40])
    else:
        conversation = get_conversation(user["id"], conversation_id)
        if conversation and conversation.get("title") == "新会话":
            rename_conversation(user["id"], conversation_id, request.goal.strip()[:40] or "新会话")

    max_execution_seconds = max(10, int_env("AGENT_MAX_EXECUTION_SECONDS", 120))
    sync_timeout = min(max(5, int_env("AGENT_SYNC_RUN_TIMEOUT_SECONDS", 60)), max_execution_seconds)
    task_id_holder = {"id": None}

    async def progress(event):
        if event.get("type") == "started":
            task_id_holder["id"] = event.get("taskId")

    try:
        result = await asyncio.wait_for(
            run_agent(request.goal, user["id"], authorization, user, conversation_id,
                      progress_callback=progress),
            sync_timeout,
        )
    except asyncio.TimeoutError:
        # 协程被取消时任务可能还停在 running，兜底标失败，避免留下僵尸任务。
        if task_id_holder["id"]:
            fail_task_if_running(task_id_holder["id"], f"同步执行超过 {sync_timeout} 秒，已终止。")
        raise HTTPException(status_code=504,
                            detail=f"Agent 同步执行超过 {sync_timeout} 秒，请改用 /agent/run/stream")
    return {"status": "completed", "result": result}


def _sse(event):
    return f"data: {json.dumps(event, ensure_ascii=False)}\n\n"


@app.post("/agent/run/stream")
async def run_agent_stream_api(request: AgentRequest, authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    enforce_daily_limit(user)
    conversation_id = request.conversation_id
    if conversation_id and not get_conversation(user["id"], conversation_id):
        raise HTTPException(status_code=404, detail="会话不存在")
    if not conversation_id:
        conversation_id = create_conversation(user["id"], request.goal[:40])
    else:
        conversation = get_conversation(user["id"], conversation_id)
        if conversation and conversation.get("title") == "新会话":
            rename_conversation(user["id"], conversation_id, request.goal.strip()[:40] or "新会话")

    queue = asyncio.Queue()
    task_id_holder = {"id": None}

    async def progress(event):
        if event.get("type") == "started":
            task_id_holder["id"] = event.get("taskId")
        await queue.put(event)

    async def worker():
        try:
            result = await run_agent(request.goal, user["id"], authorization, user,
                                     conversation_id, progress_callback=progress)
            await queue.put({"type": "completed", "result": result})
        except Exception as error:
            logger.exception("Agent 流式任务异常: taskId=%s", task_id_holder["id"])
            detail = str(error).strip()
            message = detail[:300] if detail else f"{type(error).__name__}（无详细错误信息，请查看 api-agent 日志）"
            await queue.put({"type": "error", "message": message})
        finally:
            if task_id_holder["id"]:
                fail_task_if_running(task_id_holder["id"], "流式连接中断或 Agent 执行异常，任务已终止。")
            await queue.put(None)

    async def events():
        task = asyncio.create_task(worker())
        try:
            yield _sse({"type": "connected"})
            while True:
                event = await queue.get()
                if event is None:
                    break
                yield _sse(event)
        finally:
            if not task.done():
                task.cancel()

    return StreamingResponse(events(), media_type="text/event-stream",
                             headers={"Cache-Control": "no-cache", "Connection": "keep-alive",
                                      "X-Accel-Buffering": "no"})


@app.get("/agent/tasks")
async def agent_tasks(limit: int = 20, authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    return {"data": list_tasks(user["id"], max(1, min(limit, 100)))}


@app.get("/agent/tasks/{task_id}")
async def agent_task(task_id: str, authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    task = get_task(user["id"], task_id)
    if not task:
        raise HTTPException(status_code=404, detail="任务不存在")
    return {"data": task}


@app.post("/agent/tasks/{task_id}/approve")
async def approve_agent_task(task_id: str, authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    try:
        return {"status": "completed", "result": await approve_task(task_id, user["id"], authorization, user)}
    except ValueError as error:
        raise HTTPException(status_code=400, detail=str(error))


@app.post("/agent/tasks/{task_id}/reject")
async def reject_agent_task(task_id: str, authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    try:
        return {"status": "rejected", "result": await reject_approval(task_id, user["id"])}
    except ValueError as error:
        raise HTTPException(status_code=400, detail=str(error))


@app.get("/agent/metrics")
async def agent_metrics(authorization: str | None = Header(default=None)):
    user = await current_user(authorization)
    return {"data": metrics(user["id"])}
