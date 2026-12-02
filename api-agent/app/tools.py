import inspect
import json
import logging
from typing import Any

from .gateway_client import call_gateway
from .web_search import web_search

logger = logging.getLogger(__name__)


async def call_demo_api(authorization: str | None = None, **_kwargs):
    return await call_gateway(path="/api/demo/hello", method="GET", authorization=authorization)


async def query_call_logs(start_date: str, end_date: str, interface_id: int | None = None, authorization: str | None = None):
    return await call_gateway(
        path="/api/agent/tools/call-logs", method="GET",
        params={"startDate": start_date, "endDate": end_date, "interfaceId": interface_id},
        authorization=authorization,
    )


STATIC_TOOL_DEFINITIONS = [
    {
        "name": "web_search",
        "description": (
            "联网搜索互联网公开信息。涉及最新新闻、实时数据、价格、天气、政策、"
            "近期事件，或对事实不确定时使用。回答时必须引用搜索结果中的标题和 URL。"
        ),
        "input_schema": {
            "type": "object",
            "properties": {
                "query": {"type": "string", "description": "搜索关键词或完整问题"},
                "max_results": {"type": "integer", "description": "最多返回结果数，默认5"},
            },
            "required": ["query"],
            "additionalProperties": False,
        },
    },
    {
        "name": "call_demo_api",
        "description": "调用演示业务接口，验证 API 网关和业务服务是否正常。",
        "input_schema": {"type": "object", "properties": {}, "additionalProperties": False},
    },
    {
        "name": "query_call_logs",
        "description": "查询接口调用日志并返回统计数据",
        "input_schema": {
            "type": "object",
            "properties": {
                "start_date": {"type": "string"},
                "end_date": {"type": "string"},
                "interface_id": {"type": "integer"},
            },
            "required": ["start_date", "end_date"],
        },
    },
]

TOOLS = {"call_demo_api": call_demo_api, "query_call_logs": query_call_logs}
TOOLS["web_search"] = web_search
ADMIN_ONLY_STATIC_TOOLS = {"call_demo_api", "query_call_logs"}


async def load_dynamic_tools(authorization: str | None = None) -> dict[str, dict[str, Any]]:
    response = await call_gateway("/api/agent/tools/definitions", method="GET", authorization=authorization)
    if response.get("status", 500) >= 400:
        raise RuntimeError(f"获取动态 Tool 失败: {response}")
    payload = json.loads(response.get("data") or "[]")
    dynamic = {}
    for item in payload if isinstance(payload, list) else []:
        name = item.get("name")
        interface_id = item.get("interfaceId")
        # 这三种情况过去都是静默丢弃/覆盖：Agent 少一个工具却无任何提示，排查极难。
        # tool_name 为空要在管理端用 POST /api/agent/tools/admin/auto-name 补名。
        if not name:
            logger.warning("动态工具缺少 tool_name，已跳过（interfaceId=%s，请用 auto-name 补名）", interface_id)
            continue
        if name in TOOLS:
            logger.warning("动态工具名与内置工具冲突，已跳过: %s（interfaceId=%s）", name, interface_id)
            continue
        if name in dynamic:
            logger.warning("动态工具名重复，后者被忽略: %s（interfaceId=%s 与 %s 冲突）",
                           name, interface_id, dynamic[name].get("interfaceId"))
            continue
        dynamic[name] = item
    return dynamic


def build_tool_definitions(dynamic_tools=None, include_platform_tools=True):
    definitions = [
        item for item in STATIC_TOOL_DEFINITIONS
        if include_platform_tools or item["name"] not in ADMIN_ONLY_STATIC_TOOLS
    ]
    for item in (dynamic_tools or {}).values():
        schema = item.get("inputSchema") or item.get("input_schema")
        if isinstance(schema, str):
            try:
                schema = json.loads(schema)
            except json.JSONDecodeError:
                schema = None
        definitions.append({
            "name": item["name"],
            "description": item.get("description") or "调用平台已发布接口",
            "input_schema": schema or {"type": "object", "properties": {}},
        })
    return definitions


async def invoke_dynamic_tool(item, arguments, approved=False, authorization: str | None = None,
                              user_context: dict | None = None):
    if item.get("needApproval") and not approved:
        return {"status": 202, "approval_required": True,
                "message": "该操作需要确认，Agent 未执行接口。", "tool": item["name"],
                "interfaceId": item.get("interfaceId"),
                "interfaceName": item.get("interfaceName"),
                "method": item.get("method"), "url": item.get("url"),
                "description": item.get("description")}
    if item.get("interfaceId"):
        response = await call_gateway(path="/api/agent/tools/invoke", method="POST",
                                      params={"interfaceId": item["interfaceId"]}, body=arguments,
                                      authorization=authorization)
        # api-admin 返回 HTTP 200 包装体，但实际接口状态在 JSON 的 status 字段中；
        # 解包它，避免把内部的 4xx/5xx 当成成功结果吞掉。
        if response.get("status") == 200 and isinstance(response.get("data"), str):
            try:
                payload = json.loads(response["data"])
                if isinstance(payload, dict) and isinstance(payload.get("status"), int):
                    return payload
            except json.JSONDecodeError:
                pass
        return response
    path = item.get("url", "")
    # 兜底分支只走相对路径：完整 URL 说明缺少 interfaceId，直调网关拼不出合法目标，直接拒掉。
    if "://" in path:
        return {"status": 400, "message": "动态工具缺少 interfaceId，无法调用外部地址"}
    if not path.startswith("/api/"):
        path = "/api" + (path if path.startswith("/") else "/" + path)
    method = (item.get("method") or "GET").upper()
    return await call_gateway(path=path, method=method,
                              params=arguments if method == "GET" else None,
                              body=arguments if method != "GET" else None,
                              authorization=authorization)


async def execute_tool(tool_name, arguments=None, dynamic_tools=None, approved=False,
                       authorization: str | None = None, user_context: dict | None = None):
    arguments = arguments or {}
    if tool_name in TOOLS:
        if tool_name in ADMIN_ONLY_STATIC_TOOLS and not (user_context or {}).get("is_admin"):
            return {"status": 403, "message": "该平台内部工具仅限管理员使用"}
        return _ensure_dict(await _call_static(TOOLS[tool_name], arguments, authorization), tool_name)
    if dynamic_tools and tool_name in dynamic_tools:
        return _ensure_dict(await invoke_dynamic_tool(dynamic_tools[tool_name], arguments, approved,
                                                      authorization, user_context), tool_name)
    raise ValueError(f"不存在的工具: {tool_name}")


async def _call_static(target, arguments, authorization):
    """按函数签名过滤参数：模型多给/重名键不再直接 TypeError；会话身份恒为准，不接受模型覆盖。"""
    arguments = {k: v for k, v in arguments.items() if k != "authorization"}
    try:
        signature = inspect.signature(target)
    except (TypeError, ValueError):
        return await target(**arguments, authorization=authorization)
    parameters = signature.parameters
    if any(p.kind == inspect.Parameter.VAR_KEYWORD for p in parameters.values()):
        call_args = dict(arguments)
    else:
        call_args = {k: v for k, v in arguments.items() if k in parameters}
    if "authorization" in parameters:
        call_args["authorization"] = authorization
    try:
        return await target(**call_args)
    except TypeError as error:
        return {"status": 400, "message": f"工具参数不合法: {error}"}


def _ensure_dict(result, tool_name):
    # 下游统一按 dict 处理；守住契约，避免小结果原样返回非 dict 导致 .get 炸。
    if isinstance(result, dict):
        return result
    return {"status": 500, "message": f"工具 {tool_name} 返回了非法结果类型"}
