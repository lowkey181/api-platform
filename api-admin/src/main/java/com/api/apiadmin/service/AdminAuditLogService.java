package com.api.apiadmin.service;

import cn.hutool.core.util.StrUtil;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.AdminAuditLog;
import com.api.apiadmin.entity.User;
import com.api.apiadmin.mapper.AdminAuditLogMapper;
import com.api.apiadmin.util.DateRangeUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.toolkit.JoinWrappers;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 操作审计：写入与查询。
 *
 * <p>写入侧的设计原则是「审计永远不能拖垮业务」：
 * {@link #write(AdminAuditLog)} 吞掉所有异常，只打日志。审计表不可用（缺表、超长、连接打满）
 * 时业务请求必须照常完成，不能因为记不下日志就 500。
 */
@Slf4j
@Service
public class AdminAuditLogService extends ServiceImpl<AdminAuditLogMapper, AdminAuditLog> {

    @Autowired
    private AdminAuditLogMapper adminAuditLogMapper;

    /**
     * 落一条审计记录。调用方不需要判空，也不需要 try/catch。
     */
    public void write(AdminAuditLog auditLog) {
        if (auditLog == null) {
            return;
        }
        try {
            if (auditLog.getCreateTime() == null) {
                auditLog.setCreateTime(new java.util.Date());
            }
            adminAuditLogMapper.insert(auditLog);
        } catch (Exception e) {
            // 只记日志：审计失败不应该影响业务结果
            log.error("写入操作审计失败，uri={}, module={}, reason={}",
                    auditLog.getUri(), auditLog.getModule(), e.toString());
        }
    }

    /**
     * 管理端审计分页查询。keyword 同时匹配请求路径与操作人昵称。
     */
    public SaResult adminSelectPage(Integer pageNum, Integer pageSize, String role, String module,
                                    Integer result, Long operatorId, String keyword,
                                    String startDate, String endDate) {
        LocalDateTime start = DateRangeUtil.dayStart(startDate);
        LocalDateTime end = DateRangeUtil.dayEnd(endDate);
        final String kw = StrUtil.isNotBlank(keyword) ? keyword.trim() : null;

        MPJLambdaWrapper<AdminAuditLog> wrapper = JoinWrappers.lambda(AdminAuditLog.class)
                .selectAll(AdminAuditLog.class)
                .selectAs(User::getUsername, AdminAuditLog::getUsername)
                .leftJoin(User.class, User::getId, AdminAuditLog::getOperatorId)
                .eq(StrUtil.isNotBlank(role), AdminAuditLog::getRole, role)
                .eq(StrUtil.isNotBlank(module), AdminAuditLog::getModule, module)
                .eq(result != null, AdminAuditLog::getResult, result)
                .eq(operatorId != null, AdminAuditLog::getOperatorId, operatorId)
                .ge(start != null, AdminAuditLog::getCreateTime, start)
                .le(end != null, AdminAuditLog::getCreateTime, end)
                // 将两个关键词匹配条件分组，避免影响其他筛选条件。
                .and(kw != null, w -> w.like(AdminAuditLog::getUri, kw).or().like(User::getUsername, kw))
                .orderByDesc(AdminAuditLog::getCreateTime);

        Page<AdminAuditLog> page = new Page<>(pageNum, pageSize);
        Page<AdminAuditLog> pageResult = adminAuditLogMapper.selectJoinPage(page, AdminAuditLog.class, wrapper);
        return SaResult.ok().setData(pageResult);
    }
}
