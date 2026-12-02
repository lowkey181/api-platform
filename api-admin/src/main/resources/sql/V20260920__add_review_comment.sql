-- V20260920__add_review_comment.sql
-- 外部接口审核流程：落库审核意见（驳回原因），供发布者查看。
-- 状态机：0=下架/已拒绝 1=上架 2=待审核；urlType=2 的接口上架前必经 status=2。
-- 部署前必须先执行本脚本，否则 api_interface 相关查询会因缺列报错。

ALTER TABLE api_interface
    ADD COLUMN review_comment VARCHAR(500) NULL COMMENT '审核意见（驳回原因；审核通过或重新提交时清空）'
    AFTER status;

-- 可选：清掉历史遗留的重复 url（配合网关 queryForList 兜底，建议执行）
-- ALTER TABLE api_interface ADD UNIQUE KEY uk_url_status (url, status);
