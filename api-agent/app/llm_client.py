import json
import logging
import os
from typing import Any
from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo
from urllib.parse import urlsplit

import httpx
from dotenv import load_dotenv

from .env_util import float_env, int_env

logger = logging.getLogger(__name__)

load_dotenv()

MODEL_API_KEY = os.getenv("MODEL_API_KEY")
MODEL_BASE_URL = os.getenv(
    "MODEL_BASE_URL",
    "https://dashscope.aliyuncs.com/apps/anthropic",
).rstrip("/")
MODEL_NAME = os.getenv("MODEL_NAME", "qwen3.7-flash")
MODEL_TIMEOUT = float_env("MODEL_TIMEOUT_SECONDS", 60.0)
AGENT_TIMEZONE = os.getenv("AGENT_TIMEZONE", "Asia/Shanghai")


def current_agent_time():
    try:
        return datetime.now(ZoneInfo(AGENT_TIMEZONE))
    except Exception:
        if AGENT_TIMEZONE == "Asia/Shanghai":
            return datetime.now(timezone(timedelta(hours=8)))
        raise RuntimeError(
            f"找不到时区 {AGENT_TIMEZONE}，请安装 tzdata 或修改 AGENT_TIMEZONE"
        )


async def ask_model(messages: list[dict[str, Any]], tools: list[dict[str, Any]],
                    system_override: str | None = None, on_text_delta=None):
    """调用 Anthropic Messages-compatible API，并转换为 Agent 统一格式。"""
    if not MODEL_API_KEY:
        raise RuntimeError("缺少 MODEL_API_KEY，请在 api-agent/.env 中配置")

    url = MODEL_BASE_URL
    if not url.endswith("/v1/messages"):
        url += "/v1/messages"

    now = current_agent_time()
    current_time = now.strftime("%Y-%m-%d %H:%M:%S")
    current_date = now.strftime("%Y-%m-%d")
    system_prompt = f"""
你是 API 调用 Agent，只能使用提供的工具。
当前日期是 {current_date}，当前时间是 {current_time}，时区是 {AGENT_TIMEZONE}。
涉及“今天、昨天、最近、过去 N 天”等相对时间时，必须以这个当前日期为准计算。
涉及新闻、实时数据、价格、天气、政策、近期事件，或你不确定的事实时，必须先调用 web_search。
使用 web_search 后，只能根据搜索结果回答，不要编造搜索结果中没有的信息；回答末尾列出相关来源标题和 URL。
工具结果已经足够时，直接用中文回答，不要重复调用相同工具。
    """.strip()
    if system_override:
        system_prompt = system_override

    payload = {
        "model": MODEL_NAME,
        "max_tokens": max(1, int_env("MODEL_MAX_TOKENS", 1024)),
        "system": system_prompt,
        "messages": messages,
        "tools": tools,
        "stream": True,
    }
    headers = {
        "x-api-key": MODEL_API_KEY,
        "anthropic-version": "2023-06-01",
        "content-type": "application/json",
    }

    content_blocks: dict[int, dict[str, Any]] = {}
    streamed_text = False
    usage = {"input_tokens": 0, "output_tokens": 0}
    try:
        # 模型服务是远程 HTTPS：尊重 HTTPS_PROXY/NO_PROXY 等部署环境设置。
        # 本地网关客户端仍单独使用 trust_env=False，避免 localhost 被代理。
        async with httpx.AsyncClient(timeout=MODEL_TIMEOUT, trust_env=True) as client:
            async with client.stream("POST", url, headers=headers, json=payload) as response:
                if response.is_error:
                    detail = (await response.aread()).decode(errors="replace")
                    raise RuntimeError(f"模型调用失败: HTTP {response.status_code} {detail[:500]}")

                async for line in response.aiter_lines():
                    if not line or not line.startswith("data:"):
                        continue
                    raw = line[5:].strip()
                    if raw in {"[DONE]", ""}:
                        continue
                    try:
                        event = json.loads(raw)
                    except ValueError:
                        continue

                    event_type = event.get("type")
                    if event_type == "message_start":
                        message_usage = (event.get("message") or {}).get("usage") or {}
                        usage["input_tokens"] = int(message_usage.get("input_tokens") or 0)
                        usage["output_tokens"] = int(message_usage.get("output_tokens") or 0)
                    elif event_type == "content_block_start":
                        index = event.get("index", len(content_blocks))
                        block = event.get("content_block") or {}
                        content_blocks[index] = dict(block)
                        if content_blocks[index].get("type") == "tool_use":
                            content_blocks[index]["input"] = {}
                            content_blocks[index]["_partial_json"] = ""
                    elif event_type == "content_block_delta":
                        index = event.get("index", 0)
                        delta = event.get("delta") or {}
                        block = content_blocks.setdefault(index, {})
                        if delta.get("type") == "text_delta":
                            text = delta.get("text") or ""
                            block["text"] = block.get("text", "") + text
                            streamed_text = True
                            if on_text_delta and text:
                                await on_text_delta(text)
                        elif delta.get("type") == "input_json_delta":
                            block["_partial_json"] = block.get("_partial_json", "") + (delta.get("partial_json") or "")
                    elif event_type == "message_delta":
                        delta_usage = event.get("usage") or {}
                        if delta_usage.get("output_tokens") is not None:
                            usage["output_tokens"] = int(delta_usage["output_tokens"])
                            print(f"output_tokens: {usage['output_tokens']}")
                            print(f"input_tokens: {usage['input_tokens']}")
    except httpx.RequestError as error:
        cause = error.__cause__ or error.__context__
        cause_text = f"{type(cause).__name__}: {cause}" if cause else type(error).__name__
        host = urlsplit(url).hostname or "模型服务"
        logger.exception("连接模型服务失败: host=%s", host)
        raise RuntimeError(f"无法连接模型服务 {host}（{cause_text}）") from error

    content = []
    for index in sorted(content_blocks):
        block = content_blocks[index]
        partial_json = block.pop("_partial_json", "")
        if partial_json:
            try:
                block["input"] = json.loads(partial_json)
            except ValueError as error:
                raise RuntimeError(f"模型工具参数解析失败: {error}") from error
        content.append(block)

    for block in content:
        if block.get("type") == "tool_use":
            return {
                "type": "tool_call",
                "tool_name": block["name"],
                "arguments": block.get("input") or {},
                "tool_use_id": block.get("id"),
                "assistant_content": content,
                "streamed_text": streamed_text,
                "usage": usage,
            }

    text = "".join(
        block.get("text", "")
        for block in content
        if block.get("type") == "text"
    )
    return {"type": "text", "content": text, "assistant_content": content,
            "streamed_text": streamed_text, "usage": usage}
