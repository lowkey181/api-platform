import os

import httpx

ADMIN_URL = os.getenv("ADMIN_URL", "http://127.0.0.1:9002")


async def resolve_user(authorization: str | None) -> dict:
    if not authorization:
        raise PermissionError("缺少用户 Authorization")
    async with httpx.AsyncClient(timeout=10, trust_env=False) as client:
        response = await client.get(
            f"{ADMIN_URL}/user/info",
            headers={"Authorization": authorization},
        )
    if response.status_code >= 400:
        raise PermissionError("用户登录已失效")
    payload = response.json()
    user = payload.get("data") or {}
    if not user.get("id"):
        raise PermissionError("无法识别当前用户")
    try:
        user_id = int(user["id"])
    except (TypeError, ValueError):
        raise PermissionError("无法识别当前用户")
    role = str(user.get("role") or "USER").upper()
    return {"id": user_id, "role": role, "is_admin": role == "ADMIN"}


async def resolve_user_id(authorization: str | None) -> int:
    return (await resolve_user(authorization))["id"]
