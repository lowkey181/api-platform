"""统一日志配置：进程启动时调用一次，避免各模块裸 print。

日志级别可用 LOG_LEVEL 覆盖（INFO/DEBUG/WARNING）。
uvicorn 自身也会配置 root logger，这里只在没有 handler 时兜底 basicConfig，
避免重复输出。
"""

import logging
import os


def configure_logging():
    level_name = (os.getenv("LOG_LEVEL") or "INFO").strip().upper()
    level = getattr(logging, level_name, logging.INFO)
    root = logging.getLogger()
    if not root.handlers:
        logging.basicConfig(
            level=level,
            format="%(asctime)s %(levelname)s %(name)s %(message)s",
        )
    root.setLevel(level)
    # 第三方库默认 INFO 太吵（httpx 会打每条请求），只留 WARNING 以上。
    logging.getLogger("httpx").setLevel(logging.WARNING)
    return level
