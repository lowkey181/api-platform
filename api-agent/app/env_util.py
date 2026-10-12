"""环境变量安全解析：配错时回退默认值，避免 import 期 crash 或请求期 500。"""

import os


def int_env(name, default):
    try:
        return int(os.getenv(name, default))
    except (TypeError, ValueError):
        return default


def float_env(name, default):
    try:
        return float(os.getenv(name, default))
    except (TypeError, ValueError):
        return default
