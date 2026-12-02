-- Agent 任务存储（api-agent 使用）
CREATE TABLE IF NOT EXISTS agent_conversation (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    conversation_id VARCHAR(36) NULL,
    title VARCHAR(200) NOT NULL,
    summary LONGTEXT NULL,
    archived_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    KEY idx_agent_conversation_user_updated (user_id, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS agent_message (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    conversation_id VARCHAR(36) NOT NULL,
    role VARCHAR(32) NOT NULL,
    content JSON NOT NULL,
    created_at DATETIME(6) NOT NULL,
    KEY idx_agent_message_conversation_created (conversation_id, created_at),
    CONSTRAINT fk_agent_message_conversation FOREIGN KEY (conversation_id)
        REFERENCES agent_conversation(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS agent_task (
    id VARCHAR(36) NOT NULL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    goal TEXT NOT NULL,
    status VARCHAR(32) NOT NULL,
    answer LONGTEXT NULL,
    pending_tool VARCHAR(128) NULL,
    pending_arguments JSON NULL,
    input_tokens BIGINT NOT NULL DEFAULT 0,
    output_tokens BIGINT NOT NULL DEFAULT 0,
    total_tokens BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    KEY idx_agent_task_user_created (user_id, created_at),
    KEY idx_agent_task_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS agent_task_step (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    task_id VARCHAR(36) NOT NULL,
    step_no INT NOT NULL,
    tool_name VARCHAR(128) NULL,
    arguments JSON NULL,
    result JSON NULL,
    status VARCHAR(32) NOT NULL,
    duration_ms BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    KEY idx_agent_task_step_task (task_id, step_no),
    CONSTRAINT fk_agent_task_step_task
        FOREIGN KEY (task_id) REFERENCES agent_task(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
