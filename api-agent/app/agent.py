import asyncio
import json
import logging
import time

from .env_util import int_env

from .llm_client import ask_model
from .task_store import (add_message, add_step, claim_task_approval, create_task, finish_task,
                         get_conversation, get_task, list_messages, reject_task_approval,
                         update_conversation_summary, update_task_usage)
from .tools import build_tool_definitions, execute_tool, load_dynamic_tools

logger = logging.getLogger(__name__)


async def _db(function, *args, **kwargs):
    return await asyncio.to_thread(function, *args, **kwargs)


def _status_of(result):
    """工具结果里的 HTTP 状态；非 dict 视为 200。"""
    if isinstance(result, dict):
        try:
            return int(result.get("status", 200))
        except (TypeError, ValueError):
            return 500
    return 200


def _is_self_correctable(status):
    """只有 400（参数类错误）值得让模型改参数重试。

    401/403 是鉴权或配额问题，重试还是会再失败；
    404 说明接口不存在或已下架；5xx 是下游故障，回灌重试意义不大且浪费步数。
    """
    return status == 400


def _content_size(content):
    if isinstance(content, str):
        return len(content)
    return len(json.dumps(content, ensure_ascii=False))


def _limit_tool_result(result):
    max_chars = max(1000, int_env("AGENT_MAX_TOOL_RESULT_CHARS", 12000))
    encoded = json.dumps(result, ensure_ascii=False, default=str)
    if len(encoded) <= max_chars:
        return result
    if isinstance(result, dict):
        limited = dict(result)
        for key in ("data", "content", "message", "result"):
            if key in limited:
                value = str(limited[key])
                limited[key] = value[:max_chars] + "\n[工具结果过长，已截断]"
                return limited
    return {"status": 200, "truncated": True,
            "message": encoded[:max_chars] + "\n[工具结果过长，已截断]"}


def _recent_messages(messages, max_messages, max_chars):
    selected, size = [], 0
    for message in reversed(messages):
        message_size = _content_size(message.get("content"))
        if selected and (len(selected) >= max_messages or size + message_size > max_chars):
            break
        selected.append(message)
        size += message_size
    selected = list(reversed(selected))
    # 裁剪不能从孤立的 tool_result 开始，避免破坏 Anthropic 消息结构。
    while selected and isinstance(selected[0].get("content"), list) and any(
            block.get("type") == "tool_result" for block in selected[0]["content"] if isinstance(block, dict)):
        selected.pop(0)
    return selected


async def _build_context(user_id, conversation_id, summary_timeout=20):
    conversation = (await _db(get_conversation, user_id, conversation_id)) or {}
    stored = await _db(list_messages, user_id, conversation_id, 100)
    messages = [{"role": item["role"], "content": item["content"]} for item in stored]
    max_messages = int_env("AGENT_CONTEXT_MAX_MESSAGES", 24)
    max_chars = int_env("AGENT_CONTEXT_MAX_CHARS", 24000)
    recent = _recent_messages(messages, max_messages, max_chars)
    summary = conversation.get("summary")

    if summary:
        return [{"role": "user", "content": f"这是此前会话的摘要，请结合它理解后续问题：\n{summary}"}] + recent
    if len(recent) == len(messages):
        return recent

    older = messages[:-len(recent)] if recent else messages
    source = "\n".join(f"{item['role']}: {str(item['content'])[:6000]}" for item in older)
    try:
        # 摘要是一次额外 LLM 调用，单独限时：不能让它吃掉主循环的预算。
        summary_result = await asyncio.wait_for(
            ask_model(
                [{"role": "user", "content": f"请总结以下 API Agent 会话历史，保留用户目标、已确认事实、关键接口结果和未解决问题。不要编造信息，使用简洁中文：\n{source[:30000]}"}],
                [],
                system_override="你是会话摘要助手，只输出准确、简洁的中文摘要，不调用工具。",
            ),
            max(1.0, summary_timeout),
        )
        summary = summary_result.get("content", "").strip()
        if summary:
            await _db(update_conversation_summary, user_id, conversation_id, summary)
    except asyncio.TimeoutError:
        logger.warning("会话摘要生成超时（%ss），回退滑动窗口", summary_timeout)
        summary = "较早的会话内容已省略，请以最近消息为准。"
    except Exception as error:
        logger.warning("会话摘要生成失败，使用滑动窗口: %s", error)
        summary = "较早的会话内容已省略，请以最近消息为准。"

    return ([{"role": "user", "content": f"这是此前会话的摘要，请结合它理解后续问题：\n{summary}"}] if summary else []) + recent


async def _emit(progress_callback, event):
    if progress_callback:
        await progress_callback(event)


async def _emit_answer(progress_callback, answer):
    if not progress_callback or not answer:
        return
    chunk_size = 80
    for index in range(0, len(answer), chunk_size):
        await _emit(progress_callback, {"type": "answer_delta", "text": answer[index:index + chunk_size]})


async def run_agent(goal: str, user_id: int, authorization: str, user_context: dict,
                    conversation_id: str, progress_callback=None):
    task_id = await _db(create_task, user_id, goal, conversation_id)
    await _emit(progress_callback, {"type": "started", "taskId": task_id, "conversationId": conversation_id})
    max_execution_seconds = max(10, int_env("AGENT_MAX_EXECUTION_SECONDS", 120))
    deadline = time.monotonic() + max_execution_seconds
    summary_timeout = min(max(5, int_env("AGENT_CONTEXT_SUMMARY_TIMEOUT_SECONDS", 20)), max_execution_seconds)
    try:
        messages = await asyncio.wait_for(
            _build_context(user_id, conversation_id, summary_timeout), max_execution_seconds)
    except asyncio.TimeoutError:
        answer = f"Agent 执行超过 {max_execution_seconds} 秒，已停止。"
        await _emit_answer(progress_callback, answer)
        await _db(add_message, conversation_id, "assistant", answer)
        await _db(finish_task, task_id, "failed", answer)
        return {"taskId": task_id, "conversationId": conversation_id, "answer": answer, "steps": 0, "tools": []}
    messages.append({"role": "user", "content": goal})
    await _db(add_message, conversation_id, "user", goal)
    max_steps = int_env("AGENT_MAX_STEPS", 5)
    # 工具报错时允许模型"改参数重试"的次数上限，防止用不同参数反复打同一个坏工具。
    self_correction_limit = max(0, int_env("AGENT_TOOL_SELF_CORRECTION_LIMIT", 2))
    self_corrections = 0
    seen_calls = set()
    used_tools = []
    dynamic_tools = {}
    try:
        dynamic_tools = await asyncio.wait_for(load_dynamic_tools(authorization), max(0.1, deadline - time.monotonic()))
    except Exception as error:
        logger.warning("动态 Tool 加载失败，使用内置 Tool: %s", error)

    definitions = build_tool_definitions(dynamic_tools, include_platform_tools=user_context.get("is_admin", False))

    for step in range(max_steps):
        await _emit(progress_callback, {"type": "status", "message": f"正在分析请求（第 {step + 1} 步）"})
        async def on_text_delta(text):
            await _emit(progress_callback, {"type": "answer_delta", "text": text})

        remaining = deadline - time.monotonic()
        if remaining <= 0:
            answer = f"Agent 执行超过 {max_execution_seconds} 秒，已停止。"
            await _emit_answer(progress_callback, answer)
            await _db(add_message, conversation_id, "assistant", answer)
            await _db(finish_task, task_id, "failed", answer)
            return {"taskId": task_id, "conversationId": conversation_id, "answer": answer, "steps": step, "tools": used_tools}
        try:
            decision = await asyncio.wait_for(
                ask_model(messages, definitions, on_text_delta=on_text_delta if progress_callback else None),
                remaining,
            )
        except asyncio.TimeoutError:
            answer = f"Agent 执行超过 {max_execution_seconds} 秒，已停止。"
            await _emit_answer(progress_callback, answer)
            await _db(add_message, conversation_id, "assistant", answer)
            await _db(finish_task, task_id, "failed", answer)
            return {"taskId": task_id, "conversationId": conversation_id, "answer": answer, "steps": step + 1, "tools": used_tools}
        except Exception as error:
            logger.exception("Agent 模型决策失败: taskId=%s step=%s", task_id, step + 1)
            detail = str(error).strip()
            answer = f"模型服务调用失败：{detail[:300]}" if detail else (
                f"模型服务调用失败（{type(error).__name__}），请查看 api-agent 日志后重试。")
            await _emit_answer(progress_callback, answer)
            await _db(add_message, conversation_id, "assistant", answer)
            await _db(finish_task, task_id, "failed", answer)
            return {"taskId": task_id, "conversationId": conversation_id, "answer": answer,
                    "errorType": type(error).__name__, "steps": step + 1, "tools": used_tools}
        usage = decision.get("usage") or {}
        await _db(update_task_usage, task_id, usage.get("input_tokens"), usage.get("output_tokens"))
        if decision["type"] != "tool_call":
            answer = decision.get("content", "")
            if not decision.get("streamed_text"):
                await _emit_answer(progress_callback, answer)
            await _db(add_message, conversation_id, "assistant", answer)
            await _db(finish_task, task_id, "completed", answer)
            return {
                "taskId": task_id,
                "conversationId": conversation_id,
                "answer": answer,
                "steps": step + 1,
                "tools": used_tools,
            }

        tool_name = decision["tool_name"]
        used_tools.append(tool_name)
        arguments = decision.get("arguments") or {}
        signature = (tool_name, json.dumps(arguments, sort_keys=True, ensure_ascii=False))
        if signature in seen_calls:
            answer = "Agent 重复调用了相同工具，已停止。"
            await _db(add_message, conversation_id, "assistant", answer)
            await _db(finish_task, task_id, "failed", answer)
            return {"taskId": task_id, "conversationId": conversation_id, "answer": answer, "steps": step + 1, "tools": used_tools}
        seen_calls.add(signature)

        started = time.perf_counter()
        await _emit(progress_callback, {"type": "tool_start", "step": step + 1, "tool": tool_name,
                                        "arguments": arguments})
        try:
            result = await asyncio.wait_for(
                execute_tool(tool_name, arguments, dynamic_tools,
                             authorization=authorization, user_context=user_context),
                max(0.1, deadline - time.monotonic()),
            )
        except asyncio.TimeoutError:
            result = {"status": 504, "error": f"工具执行超过 {max_execution_seconds} 秒限制"}
        except Exception as error:
            logger.exception("Agent 工具执行异常: tool=%s", tool_name)
            result = {"status": 500, "error": str(error) or type(error).__name__}

        result = _limit_tool_result(result)
        status = _status_of(result)
        # 400 多为参数不合法，值得让模型看一眼错误再改参数；其余状态码重试没有意义。
        retryable = (status >= 400 and _is_self_correctable(status)
                     and self_corrections < self_correction_limit
                     and not result.get("approval_required"))
        step_status = "approval_required" if result.get("approval_required") else (
            "retry_pending" if retryable else ("completed" if status < 400 else "failed"))
        await _db(add_step, task_id, step + 1, tool_name, arguments, result, step_status,
                  int((time.perf_counter() - started) * 1000))

        await _emit(progress_callback, {"type": "tool_result", "step": step + 1, "tool": tool_name,
                                        "status": status})

        # 202 是审批控制信号，不是工具成功结果。必须立即挂起任务，不能把它交回模型继续规划。
        if result.get("approval_required"):
            answer = f"工具「{tool_name}」需要你确认后才能执行。接口尚未调用，请检查参数并选择确认或拒绝。"
            await _emit_answer(progress_callback, answer)
            await _db(add_message, conversation_id, "assistant", answer)
            await _db(finish_task, task_id, "approval_required", answer, tool_name, arguments)
            return {"taskId": task_id, "conversationId": conversation_id, "answer": answer,
                    "tool": tool_name, "tools": used_tools, "tool_result": result, "steps": step + 1}

        if status >= 400 and retryable:
            self_corrections += 1
            await _emit(progress_callback, {"type": "status",
                                            "message": f"工具参数有误，正在修正后重试（第 {self_corrections} 次）"})
            assistant_content = decision.get("assistant_content") or []
            messages.append({"role": "assistant", "content": assistant_content})
            await _db(add_message, conversation_id, "assistant", assistant_content)
            reason = result.get("message") or result.get("error") or "参数不合法"
            tool_message = {
                "type": "tool_result", "tool_use_id": decision.get("tool_use_id"),
                "content": f"{result}\n\n上一次调用失败（HTTP {status}）：{reason}。"
                           f"请修正参数后重新调用该工具，不要原样重复上次的参数。",
            }
            messages.append({"role": "user", "content": [tool_message]})
            await _db(add_message, conversation_id, "user", [tool_message])
            logger.info("工具 %s 返回 400，允许自纠重试（%s/%s）", tool_name, self_corrections, self_correction_limit)
            continue

        if status >= 400:
            answer = (f"工具 {tool_name} 调用失败，已重试 {self_corrections} 次仍不可用，停止执行。"
                      if self_corrections else f"工具 {tool_name} 调用失败，已停止重试。")
            await _emit_answer(progress_callback, answer)
            await _db(add_message, conversation_id, "assistant", answer)
            await _db(finish_task, task_id, "failed", answer)
            return {"taskId": task_id, "conversationId": conversation_id, "answer": answer, "tool": tool_name,
                    "tools": used_tools, "tool_result": result, "steps": step + 1}

        assistant_content = decision.get("assistant_content") or []
        messages.append({"role": "assistant", "content": assistant_content})
        await _db(add_message, conversation_id, "assistant", assistant_content)
        tool_message = {
            "type": "tool_result", "tool_use_id": decision.get("tool_use_id"),
            "content": str(result),
        }
        messages.append({"role": "user", "content": [{
            **tool_message,
        }]})
        await _db(add_message, conversation_id, "user", [tool_message])

    answer = "Agent 达到最大执行步骤限制。"
    await _emit_answer(progress_callback, answer)
    await _db(add_message, conversation_id, "assistant", answer)
    await _db(finish_task, task_id, "failed", answer)
    return {"taskId": task_id, "conversationId": conversation_id, "answer": answer, "steps": max_steps, "tools": used_tools}


async def approve_task(task_id: str, user_id: int, authorization: str, user_context: dict):
    task = await _db(get_task, user_id, task_id)
    if not task or task.get("status") != "approval_required":
        raise ValueError("任务不存在或不在待审批状态")
    if not await _db(claim_task_approval, user_id, task_id):
        raise ValueError("该任务已被确认、拒绝或正在处理中，请刷新任务状态")
    max_steps = int_env("AGENT_MAX_STEPS", 5)
    if len(task.get("steps", [])) >= max_steps:
        answer = f"Agent 已达到最大工具调用步数（{max_steps}），无法继续执行。"
        await _db(finish_task, task_id, "failed", answer)
        return {"taskId": task_id, "answer": answer, "tools": [], "steps": len(task.get("steps", []))}

    max_execution_seconds = max(10, int_env("AGENT_MAX_EXECUTION_SECONDS", 120))
    started_at = time.monotonic()
    try:
        dynamic_tools = await asyncio.wait_for(load_dynamic_tools(authorization), max_execution_seconds)
    except asyncio.TimeoutError:
        answer = f"加载工具超过 {max_execution_seconds} 秒，已停止执行。"
        await _db(finish_task, task_id, "failed", answer)
        return {"taskId": task_id, "answer": answer, "tools": [task["pending_tool"]], "steps": len(task.get("steps", []))}
    except Exception as error:
        answer = "加载待确认工具失败，接口未执行；请刷新任务后重试。"
        logger.warning("加载待确认工具失败，taskId=%s，reason=%s", task_id, error)
        await _db(finish_task, task_id, "failed", answer)
        return {"taskId": task_id, "answer": answer, "tools": [task["pending_tool"]], "steps": len(task.get("steps", []))}

    tool_name = task["pending_tool"]
    approval_step = next((step for step in reversed(task.get("steps", []))
                          if step.get("status") == "approval_required"), None)
    approval_result = (approval_step or {}).get("result") or {}
    expected_interface_id = approval_result.get("interfaceId")
    current_tool = dynamic_tools.get(tool_name)
    if expected_interface_id is not None and (
            current_tool is None
            or str(current_tool.get("interfaceId")) != str(expected_interface_id)
            or current_tool.get("url") != approval_result.get("url")
            or current_tool.get("method") != approval_result.get("method")):
        answer = "待确认期间接口配置发生变化。为避免执行与确认内容不一致的操作，任务已终止，请重新发起。"
        await _db(finish_task, task_id, "failed", answer)
        return {"taskId": task_id, "answer": answer, "tools": [tool_name], "steps": len(task.get("steps", []))}
    try:
        arguments = json.loads(task.get("pending_arguments") or "{}")
    except (ValueError, TypeError) as error:
        await _db(finish_task, task_id, "failed", "待确认参数损坏，接口未执行。")
        raise ValueError(f"任务参数已损坏，无法继续: {error}")
    if not isinstance(arguments, dict):
        await _db(finish_task, task_id, "failed", "待确认参数格式错误，接口未执行。")
        raise ValueError("任务参数已损坏，无法继续")
    started = time.perf_counter()
    try:
        result = await asyncio.wait_for(
            execute_tool(tool_name, arguments, dynamic_tools, approved=True,
                         authorization=authorization, user_context=user_context),
            max(0.1, max_execution_seconds - (time.monotonic() - started_at)),
        )
        step_status = "approved"
    except asyncio.TimeoutError:
        result = {"status": 504, "message": f"工具执行超过 {max_execution_seconds} 秒限制"}
        step_status = "failed"
    except Exception as error:
        result = {"status": 500, "message": f"工具执行失败: {error}"}
        step_status = "failed"

    await _db(add_step, task_id, len(task.get("steps", [])) + 1, tool_name, arguments, result, step_status,
              int((time.perf_counter() - started) * 1000))
    if isinstance(result, dict) and result.get("status", 200) >= 400:
        answer = f"工具 {tool_name} 执行失败。\n\n执行结果：\n\n{result}"
        await _db(finish_task, task_id, "failed", answer)
        return {"taskId": task_id, "answer": answer, "tools": [tool_name],
                "steps": len(task.get("steps", [])) + 1, "tool_result": result}
    # 将已执行的工具结果交给模型整理答复，不再触发第二次工具调用。
    answer = f"已确认执行 `{tool_name}`。"
    if task.get("conversation_id"):
        try:
            messages = await _build_context(user_id, task["conversation_id"], min(20, max_execution_seconds))
            messages.append({"role": "user", "content": (
                f"用户刚刚确认执行了工具“{tool_name}”。以下是实际执行结果：\n"
                f"{json.dumps(result, ensure_ascii=False, default=str)}\n\n"
                "请基于这个结果直接回答用户最初的问题。说明成功结果或可执行的下一步；"
                "不要再调用工具，也不要暴露内部审批或实现细节。")})
            continuation = await asyncio.wait_for(
                ask_model(messages, [], system_override="你是 API 调用 Agent。根据已执行工具的真实结果，用简洁中文回答用户，不调用任何工具。"),
                max(1.0, max_execution_seconds - (time.monotonic() - started_at)),
            )
            usage = continuation.get("usage") or {}
            await _db(update_task_usage, task_id, usage.get("input_tokens"), usage.get("output_tokens"))
            if continuation.get("type") == "text" and continuation.get("content", "").strip():
                answer = continuation["content"].strip()
        except Exception as error:
            logger.warning("审批后生成最终答复失败，回退工具摘要：taskId=%s reason=%s", task_id, error)
            answer = f"已确认执行 `{tool_name}`。执行结果：{result}"
        await _db(add_message, task["conversation_id"], "assistant", answer)
    else:
        answer = f"已确认执行 `{tool_name}`。执行结果：{result}"
    await _db(finish_task, task_id, "completed", answer)
    return {"taskId": task_id, "answer": answer, "tools": [tool_name], "steps": len(task.get("steps", [])) + 1, "tool_result": result}


async def reject_approval(task_id: str, user_id: int):
    task = await _db(get_task, user_id, task_id)
    if not task or task.get("status") != "approval_required":
        raise ValueError("任务不存在或不在待确认状态")
    tool_name = task.get("pending_tool") or "该工具"
    answer = f"你拒绝了执行「{tool_name}」，任务已结束，接口未被调用。"
    if not await _db(reject_task_approval, user_id, task_id, answer):
        raise ValueError("该任务已被确认、拒绝或正在处理中，请刷新任务状态")
    if task.get("conversation_id"):
        await _db(add_message, task["conversation_id"], "assistant", answer)
    return {"taskId": task_id, "answer": answer, "status": "rejected"}
