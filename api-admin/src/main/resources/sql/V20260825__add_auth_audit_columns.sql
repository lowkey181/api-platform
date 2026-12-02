-- 认证加固迁移（在 V20260824__add_contact_auth.sql 基础上补充审计列）。
-- 幂等说明：若列已存在，可安全跳过对应的 ADD COLUMN；本脚本按增量设计。
ALTER TABLE `user`
    ADD COLUMN `last_login_ip` VARCHAR(64) NULL COMMENT '最近一次登录 IP（审计）',
    ADD COLUMN `password_updated_at` DATETIME NULL COMMENT '最近一次修改密码时间';

-- 说明：手机号已按 E.164 规范化、邮箱已按小写规范化后写入（由 AuthService.normalize 保证），
-- uk_user_phone / uk_user_email 唯一索引已由 V20260824 建立，此处不再重复创建。
