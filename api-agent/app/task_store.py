import json
import logging
import os
import threading
import uuid
from datetime import datetime, timedelta, timezone

import pymysql
from pymysql.cursors import DictCursor

from .env_util import int_env

logger = logging.getLogger(__name__)

DB_HOST = os.getenv("AGENT_DB_HOST", "127.0.0.1")
DB_PORT = int_env("AGENT_DB_PORT", 3306)
DB_USER = os.getenv("AGENT_DB_USER", "root")
DB_PASSWORD = os.getenv("AGENT_DB_PASSWORD", "123456")
DB_NAME = os.getenv("AGENT_DB_NAME", "api_platform")
# 连接池上限：Agent 一轮任务里 DB 调用是串行的（都走 to_thread），
# 但多用户并发 + 流式接口会同时跑多个任务，默认给 8 条。
POOL_SIZE = max(1, int_env("AGENT_DB_POOL_SIZE", 8))
# MySQL 默认 wait_timeout 常为 8 小时，池化的长连接空闲过久会被服务端踢掉，
# 取连接时用 ping(reconnect=True) 复活即可。
_POOL_LOCK = threading.Lock()
_POOL: list = []

_SCHEMA_READY = False


def _now():
    return datetime.now(timezone.utc).replace(tzinfo=None)


def _new_connection():
    return pymysql.connect(host=DB_HOST, port=DB_PORT, user=DB_USER, password=DB_PASSWORD,
                           database=DB_NAME, charset="utf8mb4", cursorclass=DictCursor,
                           autocommit=False)


def _take_pooled():
    """从池里取一条可用连接；池空或连接已断时返回 None。"""
    with _POOL_LOCK:
        while _POOL:
            connection = _POOL.pop()
            try:
                connection.ping(reconnect=True)
                return connection
            except Exception:
                try:
                    connection.close()
                except Exception:
                    pass
    return None


def _release(db):
    """归还连接：先回滚（正常路径已 commit，这里是幂等清理），再放回池或关闭。"""
    if db is None:
        return
    try:
        db.rollback()
    except Exception:
        # rollback 都失败说明连接已经断了，别再放回池里占槽位。
        try:
            db.close()
        except Exception:
            pass
        return
    with _POOL_LOCK:
        if len(_POOL) < POOL_SIZE:
            _POOL.append(db)
            return
    try:
        db.close()
    except Exception:
        pass


def _connect():
    global _SCHEMA_READY
    db = _take_pooled()
    if db is not None:
        return db
    db = _new_connection()
    # 建表/补列只在进程首次建连时做一次：每请求 8 条 DDL 既慢，
    # 又要求生产 DB 账号常备 CREATE/ALTER 权限（应收权，改走 migration 管理）。
    # 并发首次建连可能重复执行，DDL 均为幂等，影响可忽略。
    if not _SCHEMA_READY:
        _ensure_schema(db)
        _SCHEMA_READY = True
    return db


def _ensure_schema(db):
    with db.cursor() as cur:
        cur.execute("""CREATE TABLE IF NOT EXISTS agent_conversation (
            id VARCHAR(36) NOT NULL PRIMARY KEY, user_id BIGINT NOT NULL,
            title VARCHAR(200) NOT NULL, summary LONGTEXT NULL, archived_at DATETIME(6) NULL,
            created_at DATETIME(6) NOT NULL,
            updated_at DATETIME(6) NOT NULL,
            KEY idx_agent_conversation_user_updated (user_id, updated_at)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci""")
        cur.execute("""CREATE TABLE IF NOT EXISTS agent_message (
            id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, conversation_id VARCHAR(36) NOT NULL,
            role VARCHAR(32) NOT NULL, content JSON NOT NULL, created_at DATETIME(6) NOT NULL,
            KEY idx_agent_message_conversation_created (conversation_id, created_at),
            CONSTRAINT fk_agent_message_conversation FOREIGN KEY (conversation_id)
                REFERENCES agent_conversation(id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci""")
        cur.execute("""CREATE TABLE IF NOT EXISTS agent_task (
            id VARCHAR(36) NOT NULL PRIMARY KEY, user_id BIGINT NOT NULL, conversation_id VARCHAR(36) NULL, goal TEXT NOT NULL,
            status VARCHAR(32) NOT NULL, answer LONGTEXT NULL, pending_tool VARCHAR(128) NULL,
            pending_arguments JSON NULL, input_tokens BIGINT NOT NULL DEFAULT 0,
            output_tokens BIGINT NOT NULL DEFAULT 0, total_tokens BIGINT NOT NULL DEFAULT 0,
            created_at DATETIME(6) NOT NULL, updated_at DATETIME(6) NOT NULL,
            KEY idx_agent_task_user_created (user_id, created_at), KEY idx_agent_task_status (status)
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci""")
        cur.execute("""CREATE TABLE IF NOT EXISTS agent_task_step (
            id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, task_id VARCHAR(36) NOT NULL,
            step_no INT NOT NULL, tool_name VARCHAR(128) NULL, arguments JSON NULL, result JSON NULL,
            status VARCHAR(32) NOT NULL, duration_ms BIGINT NOT NULL DEFAULT 0, created_at DATETIME(6) NOT NULL,
            KEY idx_agent_task_step_task (task_id, step_no),
            CONSTRAINT fk_agent_task_step_task FOREIGN KEY (task_id) REFERENCES agent_task(id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci""")
        cur.execute("""SELECT COUNT(*) AS count FROM information_schema.columns
            WHERE table_schema=%s AND table_name='agent_task' AND column_name='conversation_id'""", (DB_NAME,))
        if cur.fetchone()["count"] == 0:
            cur.execute("ALTER TABLE agent_task ADD COLUMN conversation_id VARCHAR(36) NULL AFTER user_id")
        cur.execute("""SELECT COUNT(*) AS count FROM information_schema.columns
            WHERE table_schema=%s AND table_name='agent_conversation' AND column_name='summary'""", (DB_NAME,))
        if cur.fetchone()["count"] == 0:
            cur.execute("ALTER TABLE agent_conversation ADD COLUMN summary LONGTEXT NULL AFTER title")
        cur.execute("""SELECT COUNT(*) AS count FROM information_schema.columns
            WHERE table_schema=%s AND table_name='agent_conversation' AND column_name='archived_at'""", (DB_NAME,))
        if cur.fetchone()["count"] == 0:
            cur.execute("ALTER TABLE agent_conversation ADD COLUMN archived_at DATETIME(6) NULL AFTER summary")
        for column, definition in {
            "input_tokens": "BIGINT NOT NULL DEFAULT 0",
            "output_tokens": "BIGINT NOT NULL DEFAULT 0",
            "total_tokens": "BIGINT NOT NULL DEFAULT 0",
        }.items():
            cur.execute("""SELECT COUNT(*) AS count FROM information_schema.columns
                WHERE table_schema=%s AND table_name='agent_task' AND column_name=%s""", (DB_NAME, column))
            if cur.fetchone()["count"] == 0:
                cur.execute(f"ALTER TABLE agent_task ADD COLUMN {column} {definition}")
    db.commit()


def create_conversation(user_id, title="新会话"):
    conversation_id, now = str(uuid.uuid4()), _now()
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("INSERT INTO agent_conversation (id,user_id,title,created_at,updated_at) VALUES (%s,%s,%s,%s,%s)",
                        (conversation_id, user_id, (title or "新会话")[:200], now, now))
        db.commit()
        return conversation_id
    finally:
        _release(db)


def list_conversations(user_id, query="", include_archived=False, limit=50):
    db = _connect()
    try:
        with db.cursor() as cur:
            clauses = ["c.user_id=%s"]
            params = [user_id]
            if not include_archived:
                clauses.append("c.archived_at IS NULL")
            query = (query or "").strip()
            if query:
                clauses.append("(c.title LIKE %s OR EXISTS (SELECT 1 FROM agent_message m WHERE m.conversation_id=c.id AND CAST(m.content AS CHAR) LIKE %s))")
                keyword = f"%{query[:100]}%"
                params.extend([keyword, keyword])
            params.append(max(1, min(int(limit), 100)))
            cur.execute(f"SELECT c.* FROM agent_conversation c WHERE {' AND '.join(clauses)} ORDER BY c.updated_at DESC LIMIT %s", params)
            return [dict(row) for row in cur.fetchall()]
    finally:
        _release(db)


def get_conversation(user_id, conversation_id):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("SELECT * FROM agent_conversation WHERE user_id=%s AND id=%s",
                        (user_id, conversation_id))
            row = cur.fetchone()
            return dict(row) if row else None
    finally:
        _release(db)


def update_conversation_summary(user_id, conversation_id, summary):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("UPDATE agent_conversation SET summary=%s,updated_at=%s WHERE user_id=%s AND id=%s",
                        (summary, _now(), user_id, conversation_id))
        db.commit()
    finally:
        _release(db)


def rename_conversation(user_id, conversation_id, title):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("UPDATE agent_conversation SET title=%s,updated_at=%s WHERE user_id=%s AND id=%s",
                        ((title or "新会话")[:200], _now(), user_id, conversation_id))
            updated = cur.rowcount > 0
        db.commit()
        return updated
    finally:
        _release(db)


def archive_conversation(user_id, conversation_id, archived=True):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("UPDATE agent_conversation SET archived_at=%s,updated_at=%s WHERE user_id=%s AND id=%s",
                        (_now() if archived else None, _now(), user_id, conversation_id))
            updated = cur.rowcount > 0
        db.commit()
        return updated
    finally:
        _release(db)


def delete_conversation(user_id, conversation_id):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("DELETE FROM agent_conversation WHERE user_id=%s AND id=%s", (user_id, conversation_id))
            deleted = cur.rowcount > 0
        db.commit()
        return deleted
    finally:
        _release(db)


def add_message(conversation_id, role, content):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("INSERT INTO agent_message (conversation_id,role,content,created_at) VALUES (%s,%s,%s,%s)",
                        (conversation_id, role, _json(content), _now()))
            cur.execute("UPDATE agent_conversation SET updated_at=%s WHERE id=%s", (_now(), conversation_id))
        db.commit()
    finally:
        _release(db)


def list_messages(user_id, conversation_id, limit=40):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("""SELECT m.* FROM agent_message m
                JOIN agent_conversation c ON c.id=m.conversation_id
                WHERE c.user_id=%s AND c.id=%s ORDER BY m.created_at DESC LIMIT %s""",
                        (user_id, conversation_id, max(1, min(int(limit), 100))))
            rows = [dict(row) for row in cur.fetchall()]
        rows.reverse()
        return [_decode(row) for row in rows]
    finally:
        _release(db)


def _json(value):
    return json.dumps(value, ensure_ascii=False) if value is not None else None


def create_task(user_id, goal, conversation_id=None):
    task_id, now = str(uuid.uuid4()), _now()
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("INSERT INTO agent_task (id,user_id,conversation_id,goal,status,created_at,updated_at) VALUES (%s,%s,%s,%s,%s,%s,%s)",
                        (task_id, user_id, conversation_id, goal, "running", now, now))
        db.commit()
        return task_id
    finally:
        _release(db)


def update_task_usage(task_id, input_tokens=0, output_tokens=0):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("""UPDATE agent_task SET input_tokens=input_tokens+%s,
                output_tokens=output_tokens+%s, total_tokens=total_tokens+%s, updated_at=%s WHERE id=%s""",
                        (max(0, int(input_tokens or 0)), max(0, int(output_tokens or 0)),
                         max(0, int(input_tokens or 0)) + max(0, int(output_tokens or 0)), _now(), task_id))
        db.commit()
    finally:
        _release(db)


def count_tasks_since(user_id, started_at):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("SELECT COUNT(*) AS count FROM agent_task WHERE user_id=%s AND created_at >= %s",
                        (user_id, started_at))
            return int(cur.fetchone()["count"])
    finally:
        _release(db)


def add_step(task_id, step_no, tool_name, arguments, result, status, duration_ms=0):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("INSERT INTO agent_task_step (task_id,step_no,tool_name,arguments,result,status,duration_ms,created_at) VALUES (%s,%s,%s,%s,%s,%s,%s,%s)",
                        (task_id, step_no, tool_name, _json(arguments), _json(result), status, duration_ms, _now()))
            cur.execute("UPDATE agent_task SET updated_at=%s WHERE id=%s", (_now(), task_id))
        db.commit()
    finally:
        _release(db)


def finish_task(task_id, status, answer, pending_tool=None, pending_arguments=None):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("UPDATE agent_task SET status=%s,answer=%s,pending_tool=%s,pending_arguments=%s,updated_at=%s WHERE id=%s",
                        (status, answer, pending_tool, _json(pending_arguments), _now(), task_id))
        db.commit()
    finally:
        _release(db)


def claim_task_approval(user_id, task_id):
    """Atomically claim a pending approval so concurrent clicks cannot execute a tool twice."""
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("""UPDATE agent_task SET status='approving',updated_at=%s
                WHERE id=%s AND user_id=%s AND status='approval_required'""",
                        (_now(), task_id, user_id))
            claimed = cur.rowcount == 1
        db.commit()
        return claimed
    finally:
        _release(db)


def reject_task_approval(user_id, task_id, answer):
    """Finish a pending task as rejected; do not overwrite a simultaneous approval."""
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("""UPDATE agent_task SET status='rejected',answer=%s,pending_tool=NULL,
                pending_arguments=NULL,updated_at=%s
                WHERE id=%s AND user_id=%s AND status='approval_required'""",
                        (answer, _now(), task_id, user_id))
            rejected = cur.rowcount == 1
        db.commit()
        return rejected
    finally:
        _release(db)


def fail_task_if_running(task_id, answer):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("""UPDATE agent_task SET status='failed',answer=%s,updated_at=%s
                WHERE id=%s AND status='running'""", (answer, _now(), task_id))
        db.commit()
    finally:
        _release(db)


def cleanup_stale_tasks(user_id=None, max_age_seconds=600):
    try:
        window = int(max_age_seconds)
    except (TypeError, ValueError):
        window = 600
    cutoff = _now() - timedelta(seconds=max(60, window))
    db = _connect()
    try:
        with db.cursor() as cur:
            if user_id is None:
                cur.execute("""UPDATE agent_task SET status='failed',
                    answer=CASE WHEN status='approving'
                        THEN '确认执行过程超时，接口结果可能未知，请先检查调用记录。'
                        ELSE '任务超过允许等待时间，已自动终止。' END,updated_at=%s
                    WHERE status IN ('running','approving') AND updated_at < %s""", (_now(), cutoff))
            else:
                cur.execute("""UPDATE agent_task SET status='failed',
                    answer=CASE WHEN status='approving'
                        THEN '确认执行过程超时，接口结果可能未知，请先检查调用记录。'
                        ELSE '任务超过允许等待时间，已自动终止。' END,updated_at=%s
                    WHERE user_id=%s AND status IN ('running','approving') AND updated_at < %s""",
                            (_now(), user_id, cutoff))
        db.commit()
    finally:
        _release(db)


def _decode(row):
    for field in ("pending_arguments", "arguments", "result", "content"):
        if field in row and isinstance(row[field], str):
            try:
                row[field] = json.loads(row[field])
            except json.JSONDecodeError:
                pass
    return row


def _with_steps(db, task):
    with db.cursor() as cur:
        cur.execute("SELECT * FROM agent_task_step WHERE task_id=%s ORDER BY step_no", (task["id"],))
        task["steps"] = [_decode(dict(row)) for row in cur.fetchall()]
    return _decode(task)


def list_tasks(user_id, limit=20):
    cleanup_stale_tasks(user_id, os.getenv("AGENT_STALE_TASK_SECONDS", "600"))
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("SELECT * FROM agent_task WHERE user_id=%s ORDER BY created_at DESC LIMIT %s",
                        (user_id, max(1, min(int(limit), 100))))
            tasks = [dict(row) for row in cur.fetchall()]
        return [_with_steps(db, task) for task in tasks]
    finally:
        _release(db)


def get_task(user_id, task_id):
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("SELECT * FROM agent_task WHERE user_id=%s AND id=%s", (user_id, task_id))
            row = cur.fetchone()
        return _with_steps(db, dict(row)) if row else None
    finally:
        _release(db)


def metrics(user_id):
    cleanup_stale_tasks(user_id, os.getenv("AGENT_STALE_TASK_SECONDS", "600"))
    db = _connect()
    try:
        with db.cursor() as cur:
            cur.execute("SELECT status,COUNT(*) AS count FROM agent_task WHERE user_id=%s GROUP BY status", (user_id,))
            rows = cur.fetchall()
            cur.execute("SELECT COUNT(*) AS count,COALESCE(AVG(s.duration_ms),0) AS avg_ms FROM agent_task_step s JOIN agent_task t ON t.id=s.task_id WHERE t.user_id=%s", (user_id,))
            steps = cur.fetchone()
            cur.execute("""SELECT COALESCE(SUM(t.input_tokens),0) AS input_tokens,
                COALESCE(SUM(t.output_tokens),0) AS output_tokens,
                COALESCE(SUM(t.total_tokens),0) AS total_tokens
                FROM agent_task t WHERE t.user_id=%s""", (user_id,))
            usage = cur.fetchone()
        return {"tasks": {row["status"]: row["count"] for row in rows},
                "toolCalls": steps["count"],
                "averageToolDurationMs": round(float(steps["avg_ms"]), 2),
                "tokenUsage": {"inputTokens": int(usage["input_tokens"]),
                                "outputTokens": int(usage["output_tokens"]),
                                "totalTokens": int(usage["total_tokens"] )}}
    finally:
        _release(db)
