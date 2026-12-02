-- ============================================
-- API 开放平台 - 接口发布 & 结构化参数
-- ============================================

-- 1. 扩展 api_interface 表
ALTER TABLE api_interface
    ADD COLUMN category      VARCHAR(50)   DEFAULT '其他'     COMMENT '接口分类',
    ADD COLUMN tags          VARCHAR(200)  DEFAULT ''         COMMENT '标签，逗号分隔',
    ADD COLUMN version       VARCHAR(20)   DEFAULT 'v1.0'     COMMENT '版本号',
    ADD COLUMN author_id     BIGINT        DEFAULT 0          COMMENT '发布者用户ID，0=平台官方',
    ADD COLUMN author_name   VARCHAR(50)   DEFAULT ''         COMMENT '发布者名称',
    ADD COLUMN webhook_url   VARCHAR(500)  DEFAULT ''         COMMENT 'webhook 地址（调用后回调）',
    ADD COLUMN timeout_ms    INT           DEFAULT 5000       COMMENT '接口超时时间（毫秒）',
    ADD COLUMN retry_count   INT           DEFAULT 0          COMMENT '失败重试次数',
    ADD COLUMN pricing_type  TINYINT       DEFAULT 1          COMMENT '计费类型 1=按次 2=包月',
    ADD COLUMN daily_limit   INT           DEFAULT NULL       COMMENT '每日调用上限，null=不限',
    ADD COLUMN url_type      TINYINT       DEFAULT 1          COMMENT '路径类型 1=内部路径(/api/xxx) 2=外部全URL(http://...)',
    ADD COLUMN external_url  VARCHAR(1024) DEFAULT NULL       COMMENT '外部接口真实地址(url_type=2 时由网关代理转发到该地址)，内部接口为 NULL',
    ADD COLUMN response_type VARCHAR(50)  DEFAULT 'json'     COMMENT '返回类型 json/xml/text',
    ADD COLUMN is_official   TINYINT       DEFAULT 1          COMMENT '1=平台官方 0=用户发布',
    ADD COLUMN INDEX idx_author (author_id),
    ADD COLUMN INDEX idx_category (category);

-- 2. 新建 api_interface_param 表（接口输入/输出参数）
CREATE TABLE IF NOT EXISTS api_interface_param (
    id          BIGINT        AUTO_INCREMENT PRIMARY KEY,
    interface_id BIGINT       NOT NULL               COMMENT '所属接口ID',
    param_type  VARCHAR(20)   NOT NULL               COMMENT '参数类型：request / response',
    param_name  VARCHAR(100)  NOT NULL               COMMENT '参数名',
    data_type   VARCHAR(50)   NOT NULL               COMMENT '数据类型：string/integer/number/boolean/object/array',
    description VARCHAR(500)  DEFAULT ''             COMMENT '参数说明',
    required    TINYINT       DEFAULT 0              COMMENT '是否必填 1=必填 0=可选',
    example     VARCHAR(1000) DEFAULT ''             COMMENT '示例值',
    default_val VARCHAR(500)  DEFAULT ''             COMMENT '默认值',
    sort_order  INT           DEFAULT 0              COMMENT '展示顺序',
    parent_id   BIGINT        DEFAULT 0              COMMENT '父参数ID（嵌套对象时用）',
    created_at  DATETIME      DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME      DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_interface (interface_id),
    INDEX idx_interface_type (interface_id, param_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='API接口参数定义表';

-- 3. 扩展 api_product 表（套餐）
ALTER TABLE api_product
    ADD COLUMN days    INT    DEFAULT 0     COMMENT '有效天数，0=永久',
    ADD COLUMN feature VARCHAR(500) DEFAULT '' COMMENT '套餐特色说明';

-- 4. Agent Tool 元数据
ALTER TABLE api_interface
    ADD COLUMN agent_enabled TINYINT DEFAULT 0 COMMENT '是否允许 Agent 发现并调用',
    ADD COLUMN tool_name VARCHAR(100) DEFAULT NULL COMMENT 'Agent Tool 名称',
    ADD COLUMN tool_description VARCHAR(1000) DEFAULT NULL COMMENT 'Agent Tool 描述',
    ADD COLUMN input_schema JSON DEFAULT NULL COMMENT 'Agent 输入 JSON Schema',
    ADD COLUMN risk_level TINYINT DEFAULT 0 COMMENT '风险等级 0只读 1低风险 2高风险',
    ADD COLUMN need_approval TINYINT DEFAULT 0 COMMENT '是否需要人工审批';
