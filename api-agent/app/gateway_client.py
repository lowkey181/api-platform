import hashlib
import hmac
import logging
import os
import time
import uuid

import httpx
from dotenv import load_dotenv

load_dotenv()

logger = logging.getLogger(__name__)

GATEWAY_URL = os.getenv("GATEWAY_URL", "http://127.0.0.1:8090")
ACCESS_KEY = os.getenv("AGENT_ACCESS_KEY")
SECRET_KEY = os.getenv("AGENT_SECRET_KEY")
AGENT_INTERNAL_TOKEN = os.getenv("AGENT_INTERNAL_TOKEN") or os.getenv("API_INTERNAL_TOKEN", "")


def build_headers(authorization: str | None = None):
    if not ACCESS_KEY or not SECRET_KEY:
        raise RuntimeError("缺少 AGENT_ACCESS_KEY 或 AGENT_SECRET_KEY")

    timestamp = str(int(time.time() * 1000))
    # nonce 用完整 32 位随机串：8 字符仅 32bit 熵，并发稍高即碰撞被网关判重放。
    nonce = uuid.uuid4().hex
    raw = f"accessKey={ACCESS_KEY}&nonce={nonce}&timestamp={timestamp}"
    sign = hmac.new(
        SECRET_KEY.encode("utf-8"), raw.encode("utf-8"), hashlib.sha256
    ).hexdigest()

    headers = {
        "accessKey": ACCESS_KEY,
        "timestamp": timestamp,
        "nonce": nonce,
        "sign": sign,
    }
    if authorization:
        headers["Authorization"] = authorization
    if AGENT_INTERNAL_TOKEN:
        headers["X-Internal-Token"] = AGENT_INTERNAL_TOKEN
    return headers


async def call_gateway(path: str, method="GET", params=None, body=None, authorization: str | None = None):
    url = GATEWAY_URL + path

    if path.startswith("/api/agent/") and not AGENT_INTERNAL_TOKEN:
        raise RuntimeError("缺少 AGENT_INTERNAL_TOKEN/API_INTERNAL_TOKEN")

    # 只记方法与路径：URL 上的 query 可能带业务参数，不进日志。
    logger.info("调用网关: %s %s", method, path)

    # 不读取系统代理，避免 localhost 请求被代理转发成空的 502。
    async with httpx.AsyncClient(timeout=10, trust_env=False) as client:
        response = await client.request(
            method=method,
            url=url,
            headers=build_headers(authorization),
            params=params,
            json=body,
        )

    logger.info("网关响应状态: %s %s", method, path)
    if response.is_error:
        # 截断记录，避免把上游整份业务响应写进日志。
        logger.warning("网关错误响应 %s %s: %s", method, path, response.text[:300])

    return {
        "status": response.status_code,
        "data": response.text,
    }
