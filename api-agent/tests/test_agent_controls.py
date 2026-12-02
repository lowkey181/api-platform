import json
import os
import unittest
from unittest.mock import AsyncMock, MagicMock, patch

from app import task_store
from app.agent import _is_self_correctable, _limit_tool_result, _recent_messages, _status_of
from app.tools import load_dynamic_tools


class AgentControlTests(unittest.TestCase):
    def test_tool_result_is_truncated(self):
        old_value = os.environ.get("AGENT_MAX_TOOL_RESULT_CHARS")
        os.environ["AGENT_MAX_TOOL_RESULT_CHARS"] = "1000"
        try:
            result = _limit_tool_result({"status": 200, "data": "x" * 5000})
            self.assertTrue(result["data"].endswith("[工具结果过长，已截断]"))
            self.assertLessEqual(len(result["data"]), 1000 + 20)
        finally:
            if old_value is None:
                os.environ.pop("AGENT_MAX_TOOL_RESULT_CHARS", None)
            else:
                os.environ["AGENT_MAX_TOOL_RESULT_CHARS"] = old_value

    def test_recent_messages_does_not_start_with_tool_result(self):
        messages = [
            {"role": "assistant", "content": "旧消息"},
            {"role": "user", "content": [{"type": "tool_result", "content": "结果"}]},
            {"role": "assistant", "content": "最新回答"},
        ]
        recent = _recent_messages(messages, max_messages=2, max_chars=10000)
        self.assertEqual(recent[0]["role"], "assistant")
        self.assertFalse(
            isinstance(recent[0]["content"], list)
            and recent[0]["content"][0].get("type") == "tool_result"
        )


class ToolSelfCorrectionTests(unittest.TestCase):
    """只有参数类错误（400）允许回灌给模型重试，权限/不存在/下游故障一律终止。"""

    def test_only_400_is_self_correctable(self):
        self.assertTrue(_is_self_correctable(400))
        for status in (401, 403, 404, 429, 500, 502, 504):
            self.assertFalse(_is_self_correctable(status), status)

    def test_status_of_result(self):
        self.assertEqual(_status_of({"status": 403}), 403)
        self.assertEqual(_status_of({"status": "502"}), 502)
        self.assertEqual(_status_of({}), 200)
        self.assertEqual(_status_of("not a dict"), 200)
        self.assertEqual(_status_of({"status": None}), 500)


class DynamicToolLoadingTests(unittest.IsolatedAsyncioTestCase):
    async def test_blank_reserved_and_duplicate_names_are_skipped(self):
        payload = [
            {"name": "", "interfaceId": 1},
            {"name": "web_search", "interfaceId": 2},
            {"name": "weather_query", "interfaceId": 3},
            {"name": "weather_query", "interfaceId": 4},
        ]
        with patch("app.tools.call_gateway",
                   new=AsyncMock(return_value={"status": 200, "data": json.dumps(payload)})):
            result = await load_dynamic_tools("token")
        self.assertEqual(list(result), ["weather_query"])
        self.assertEqual(result["weather_query"]["interfaceId"], 3)


class ConnectionPoolTests(unittest.TestCase):
    def setUp(self):
        task_store._POOL.clear()

    def tearDown(self):
        task_store._POOL.clear()

    def test_release_returns_connection_to_pool(self):
        connection = MagicMock()
        task_store._release(connection)
        self.assertEqual(task_store._POOL, [connection])
        connection.rollback.assert_called_once()
        connection.close.assert_not_called()

    def test_release_closes_when_pool_is_full(self):
        for _ in range(task_store.POOL_SIZE):
            task_store._POOL.append(MagicMock())
        connection = MagicMock()
        task_store._release(connection)
        connection.close.assert_called_once()
        self.assertEqual(len(task_store._POOL), task_store.POOL_SIZE)

    def test_release_ignores_broken_connection(self):
        connection = MagicMock()
        connection.rollback.side_effect = RuntimeError("connection lost")
        task_store._release(connection)
        self.assertEqual(task_store._POOL, [])


if __name__ == "__main__":
    unittest.main()
