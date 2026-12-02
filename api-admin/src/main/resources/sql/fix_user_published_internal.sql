-- =============================================================================
-- 修复：内部接口（url_type=1）只能由管理员发布
-- -----------------------------------------------------------------------------
-- 网关会将 url_type=1 的接口转发到内部服务，不经过出网校验。
-- 仅管理员可发布内部接口；本脚本清理普通用户创建的内部接口记录。
--
-- author_id = 0 表示平台接口；author_id > 0 表示用户发布的接口。
-- =============================================================================

-- ---------- 第 1 步：先查（只读，不改任何数据）----------
-- 把结果贴出来核对，特别注意 url 是否指向了不该被外部触达的内部端点。
SELECT id,
       name,
       url,
       method,
       author_id,
       status          AS 当前状态,
       is_official
FROM api_interface
WHERE url_type = 1
  AND author_id > 0
ORDER BY id;

-- ---------- 第 2 步：确认无误后，下架这些接口（status=0 网关不再路由）----------
-- 只下架不删除，保留数据供复核；若确需彻底清理，可改用 DELETE。
UPDATE api_interface
SET status = 0
WHERE url_type = 1
  AND author_id > 0
  AND status <> 0;

-- ---------- 第 3 步：复核（应返回 0 行）----------
SELECT id, name, url, author_id, status
FROM api_interface
WHERE url_type = 1
  AND author_id > 0
  AND status = 1;
