import os
from typing import Any

import httpx
from dotenv import load_dotenv


load_dotenv()


async def web_search(query: str, max_results: int = 5, **_kwargs) -> dict[str, Any]:
    """Search the public web through Tavily and return source snippets for the LLM."""
    api_key = os.getenv("TAVILY_API_KEY")
    if not api_key or api_key == "your_tavily_api_key":
        return {"status": 503, "message": "未配置 TAVILY_API_KEY，暂时无法联网搜索"}

    query = (query or "").strip()
    if not query:
        return {"status": 400, "message": "搜索关键词不能为空"}

    try:
        limit = int(max_results)
    except (TypeError, ValueError):
        limit = 5
    limit = max(1, min(limit, int(os.getenv("WEB_SEARCH_MAX_RESULTS", "5"))))

    payload = {
        "api_key": api_key,
        "query": query[:500],
        "search_depth": os.getenv("WEB_SEARCH_DEPTH", "basic"),
        "max_results": limit,
        "include_answer": False,
        "include_raw_content": False,
    }

    try:
        async with httpx.AsyncClient(
            timeout=float(os.getenv("WEB_SEARCH_TIMEOUT_SECONDS", "20")),
            trust_env=False,
        ) as client:
            response = await client.post("https://api.tavily.com/search", json=payload)
        response.raise_for_status()
        data = response.json()
    except httpx.HTTPStatusError as error:
        detail = error.response.text[:300]
        return {"status": 502, "message": f"联网搜索服务返回错误: {detail}"}
    except Exception as error:
        return {"status": 502, "message": f"联网搜索失败: {error}"}

    results = []
    for item in data.get("results", []):
        results.append({
            "title": item.get("title", ""),
            "url": item.get("url", ""),
            "content": (item.get("content") or "")[:3000],
        })

    return {
        "status": 200,
        "query": query,
        "results": results,
    }
