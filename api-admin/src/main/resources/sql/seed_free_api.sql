-- ============================================
-- API 开放平台 - 免费接口种子数据（无需密钥的公开 API）
-- 说明：
--   1. 这些接口由 api-service 的 /free-api 模块代理（见 api-service freeapi 包）。
--   2. 全部为只读 GET 接口，risk_level=0，agent_enabled=1，可直接被 Agent 发现调用。
--   3. 幂等：已存在相同 url 的行不会重复插入，可重复执行。
-- ============================================

INSERT INTO api_interface
    (name, url, method, description, category, tags, version, author_id, author_name,
     timeout_ms, retry_count, pricing_type, url_type, external_url, response_type,
     is_official, agent_enabled, tool_name, tool_description, input_schema,
     risk_level, need_approval, status)
SELECT '实时天气查询', '/free-api/weather', 'GET',
       '基于 Open-Meteo 的实时天气查询，无需 API 密钥，按经纬度返回当前温度、风速、风向与天气代码。',
       '天气', '免费,无需密钥,天气', 'v1.0', 0, '平台官方',
       10000, 1, 1, 1, NULL, 'json',
       1, 1, 'get_weather',
       '根据经纬度查询指定地点的实时天气（温度、风速、风向、天气状况）',
       '{"type":"object","properties":{"lat":{"type":"number","description":"纬度"},"lon":{"type":"number","description":"经度"}},"required":["lat","lon"]}',
       0, 0, 1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM api_interface WHERE url = '/free-api/weather');

INSERT INTO api_interface
    (name, url, method, description, category, tags, version, author_id, author_name,
     timeout_ms, retry_count, pricing_type, url_type, external_url, response_type,
     is_official, agent_enabled, tool_name, tool_description, input_schema,
     risk_level, need_approval, status)
SELECT '随机狗狗图片', '/free-api/dog', 'GET',
       '调用 Dog CEO 返回一张随机狗狗图片地址，无需 API 密钥。',
       '娱乐', '免费,无需密钥,图片', 'v1.0', 0, '平台官方',
       10000, 1, 1, 1, NULL, 'json',
       1, 1, 'get_random_dog',
       '返回一张随机狗狗图片的 URL',
       '{"type":"object","properties":{}}',
       0, 0, 1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM api_interface WHERE url = '/free-api/dog');

INSERT INTO api_interface
    (name, url, method, description, category, tags, version, author_id, author_name,
     timeout_ms, retry_count, pricing_type, url_type, external_url, response_type,
     is_official, agent_enabled, tool_name, tool_description, input_schema,
     risk_level, need_approval, status)
SELECT '猫咪冷知识', '/free-api/cat-fact', 'GET',
       '调用 Cat Facts 返回一条随机猫咪相关冷知识，无需 API 密钥。',
       '知识', '免费,无需密钥,冷知识', 'v1.0', 0, '平台官方',
       10000, 1, 1, 1, NULL, 'json',
       1, 1, 'get_cat_fact',
       '返回一条随机的猫咪冷知识',
       '{"type":"object","properties":{}}',
       0, 0, 1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM api_interface WHERE url = '/free-api/cat-fact');

INSERT INTO api_interface
    (name, url, method, description, category, tags, version, author_id, author_name,
     timeout_ms, retry_count, pricing_type, url_type, external_url, response_type,
     is_official, agent_enabled, tool_name, tool_description, input_schema,
     risk_level, need_approval, status)
SELECT '姓名猜年龄', '/free-api/age', 'GET',
       '调用 Agify 根据姓名预测年龄与样本数量，无需 API 密钥。',
       '工具', '免费,无需密钥,趣味', 'v1.0', 0, '平台官方',
       10000, 1, 1, 1, NULL, 'json',
       1, 1, 'guess_age_by_name',
       '根据姓名预测可能的年龄（基于 Agify 公开数据）',
       '{"type":"object","properties":{"name":{"type":"string","description":"待预测的姓名"}},"required":["name"]}',
       0, 0, 1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM api_interface WHERE url = '/free-api/age');

INSERT INTO api_interface
    (name, url, method, description, category, tags, version, author_id, author_name,
     timeout_ms, retry_count, pricing_type, url_type, external_url, response_type,
     is_official, agent_enabled, tool_name, tool_description, input_schema,
     risk_level, need_approval, status)
SELECT '示例用户列表', '/free-api/users', 'GET',
       '调用 JSONPlaceholder 返回一组示例用户数据，用于演示与测试，无需 API 密钥。',
       '示例数据', '免费,无需密钥,示例', 'v1.0', 0, '平台官方',
       10000, 1, 1, 1, NULL, 'json',
       1, 1, 'list_sample_users',
       '返回一组 JSONPlaceholder 示例用户（姓名、邮箱、城市等）',
       '{"type":"object","properties":{}}',
       0, 0, 1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM api_interface WHERE url = '/free-api/users');

INSERT INTO api_interface
    (name, url, method, description, category, tags, version, author_id, author_name,
     timeout_ms, retry_count, pricing_type, url_type, external_url, response_type,
     is_official, agent_enabled, tool_name, tool_description, input_schema,
     risk_level, need_approval, status)
SELECT '随机笑话', '/free-api/joke', 'GET',
       '调用 Official Joke API 返回一条随机笑话（含 setup 与 punchline），无需 API 密钥。',
       '娱乐', '免费,无需密钥,笑话', 'v1.0', 0, '平台官方',
       10000, 1, 1, 1, NULL, 'json',
       1, 1, 'get_random_joke',
       '返回一条随机笑话（含铺垫与 punchline）',
       '{"type":"object","properties":{}}',
       0, 0, 1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM api_interface WHERE url = '/free-api/joke');

INSERT INTO api_interface
    (name, url, method, description, category, tags, version, author_id, author_name,
     timeout_ms, retry_count, pricing_type, url_type, external_url, response_type,
     is_official, agent_enabled, tool_name, tool_description, input_schema,
     risk_level, need_approval, status)
SELECT '随机是非问答', '/free-api/yes-no', 'GET',
       '调用 YesNo API 返回一个随机的是/否答案及配套 GIF，无需 API 密钥。',
       '工具', '免费,无需密钥,趣味', 'v1.0', 0, '平台官方',
       10000, 1, 1, 1, NULL, 'json',
       1, 1, 'random_yes_no',
       '返回一个随机的是/否答案及配套动图',
       '{"type":"object","properties":{}}',
       0, 0, 1
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM api_interface WHERE url = '/free-api/yes-no');
