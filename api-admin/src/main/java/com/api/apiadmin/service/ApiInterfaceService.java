package com.api.apiadmin.service;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.UserInterfaceAuth;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.api.apiadmin.mapper.UserInterfaceAuthMapper;
import com.api.apiadmin.util.ExternalUrlValidator;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Objects;

@Service
public class ApiInterfaceService extends ServiceImpl<ApiInterfaceMapper, ApiInterface> {

    @Autowired
    private ApiInterfaceMapper apiInterfaceMapper;
    @Autowired
    private UserInterfaceAuthMapper userInterfaceAuthMapper;

    public Result insert(ApiInterface apiInterface) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean admin = isAdmin(authentication);
        // 防批量赋值（mass assignment）：服务器托管字段一律忽略客户端传入
        apiInterface.setId(null);
        apiInterface.setCreateTime(null);
        apiInterface.setMinPrice(null);
        apiInterface.setReviewComment(null);
        // 普通用户只能发布自己的接口，不能伪造作者身份。
        if (!admin) {
            Long currentUserId = currentUserId(authentication);
            if (currentUserId == null) return Result.error(401, "未登录");
            apiInterface.setAuthorId(currentUserId);
        }
        if (apiInterface.getAuthorId() == null) {
            apiInterface.setIsOfficial(1);
        } else {
            apiInterface.setIsOfficial(0);
        }

        // 初始状态由服务端按 urlType 决定，status 不接受前端传入：
        // 外部接口(urlType=2)强制进入"待审核"(2)，审核通过后才上架(1)；
        // 内部接口保持原有行为（默认上架，传 0 可下架）。
        Integer urlType = apiInterface.getUrlType() == null ? 1 : apiInterface.getUrlType();
        apiInterface.setUrlType(urlType);
        // 内部接口(urlType=1)的 url 会被网关当作【请求路径】路由到后端内部服务：
        // GatewayConfig 里 /api/** 转发到 api-service、/api/agent/** 转发到 api-admin(9002)。
        // 也就是说发布者能自选打到内部服务的哪个端点——例如建一条
        // url=/api/agent/tools/list 的内部接口，就借网关触达了本不该对外开放的管理面接口。
        // 因此内部接口只能由管理员发布；普通用户只能发布受审核与 EgressGuard 约束的外部接口。
        if (urlType != null && urlType == 1 && !admin) {
            return Result.error(403, "内部接口仅管理员可发布，普通用户请发布外部 URL 接口");
        }
        if (urlType == 2) {
            String urlError = ExternalUrlValidator.validate(apiInterface.getExternalUrl());
            if (urlError != null) {
                return Result.error(400, urlError);
            }
            apiInterface.setStatus(2);
        } else {
            // 内部接口不允许残留外链地址，防止后续改 urlType 时漏检
            apiInterface.setExternalUrl(null);
            Integer requested = apiInterface.getStatus();
            apiInterface.setStatus(requested != null && requested == 0 ? 0 : 1);
        }
        apiInterfaceMapper.insert(apiInterface);

        if (apiInterface.getAuthorId() != null && apiInterface.getAuthorId() > 0) {
            LambdaQueryWrapper<UserInterfaceAuth> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(UserInterfaceAuth::getUserId, apiInterface.getAuthorId())
                   .eq(UserInterfaceAuth::getInterfaceId, apiInterface.getId());
            if (userInterfaceAuthMapper.selectCount(wrapper) == 0) {
                UserInterfaceAuth auth = new UserInterfaceAuth();
                auth.setUserId(apiInterface.getAuthorId());
                auth.setInterfaceId(Long.valueOf(apiInterface.getId()));
                auth.setMaxCallCount(-1L);
                auth.setUsedCallCount(0L);
                auth.setExpireTime(java.time.LocalDateTime.now().plusYears(1));
                auth.setStatus(1);
                userInterfaceAuthMapper.insert(auth);
            }
        }
        return Result.ok(apiInterface.getId());
    }

    public Result update(ApiInterface apiInterface) {
        ApiInterface existing = apiInterface.getId() == null ? null : apiInterfaceMapper.selectById(apiInterface.getId());
        if (existing == null || !canManage(existing.getAuthorId())) return Result.error(403, "无权修改该接口");
        boolean admin = isAdmin(SecurityContextHolder.getContext().getAuthentication());

        // 防批量赋值：作者身份/官方标识/创建时间/审核意见不允许经由 update 变更
        apiInterface.setAuthorId(existing.getAuthorId());
        apiInterface.setIsOfficial(existing.getIsOfficial());
        apiInterface.setCreateTime(existing.getCreateTime());
        apiInterface.setMinPrice(null);
        apiInterface.setReviewComment(null);

        // 安全关键字段是否被修改（null 表示前端未传该字段，按未变更处理）
        boolean securityChanged =
                (apiInterface.getUrl() != null && !apiInterface.getUrl().equals(existing.getUrl()))
                || (apiInterface.getUrlType() != null && !Objects.equals(apiInterface.getUrlType(), existing.getUrlType()))
                || (apiInterface.getExternalUrl() != null && !apiInterface.getExternalUrl().equals(existing.getExternalUrl()))
                || (apiInterface.getMethod() != null && !apiInterface.getMethod().equals(existing.getMethod()));

        Integer newUrlType = apiInterface.getUrlType() != null ? apiInterface.getUrlType() : existing.getUrlType();

        // 非管理员不能变更接口类型或修改内部接口路径；外部地址变更后需重新审核。
        if (!admin) {
            if (apiInterface.getUrlType() != null
                    && !Objects.equals(apiInterface.getUrlType(), existing.getUrlType())) {
                return Result.error(403, "路径类型仅管理员可变更");
            }
            if (newUrlType != null && newUrlType == 1
                    && apiInterface.getUrl() != null && !apiInterface.getUrl().equals(existing.getUrl())) {
                return Result.error(403, "内部接口的路由路径仅管理员可修改");
            }
        }

        if (newUrlType != null && newUrlType == 2) {
            // 外部接口：最终生效的 externalUrl 必须通过基础校验
            String effectiveUrl = apiInterface.getExternalUrl() != null
                    ? apiInterface.getExternalUrl() : existing.getExternalUrl();
            String urlError = ExternalUrlValidator.validate(effectiveUrl);
            if (urlError != null) {
                return Result.error(400, urlError);
            }
        }

        if (admin) {
            // 管理员可显式设置 status（审核通过/驳回走这里）；未传时保持现状，
            // 但管理员改了安全字段且接口为外部类型时，同样回退待审核
            if (apiInterface.getStatus() == null) {
                apiInterface.setStatus(securityChanged && newUrlType != null && newUrlType == 2
                        ? 2 : existing.getStatus());
            }
        } else {
            // 普通用户：status 不直接信任前端传入，按安全规则收敛：
            // - 任何类型：作者可下架自己的接口（1/2 → 0，减少暴露无风险）
            // - 外部接口：0/2 → 1 必须走管理员审核（review 端点），作者无权自行上架
            // - 内部接口：作者无权自行上架（内部接口本就只由管理员发布，此处兜住历史脏数据）
            // - 改了 url/urlType/externalUrl/method 任一安全字段 → 外部接口回退"待审核"（网关按 status=1 路由，等同下架）
            if (securityChanged) {
                if (newUrlType != null && newUrlType == 2) {
                    apiInterface.setStatus(2); // 外部接口：回退待审核
                } else {
                    // 内部接口：保持现状，绝不因为作者的一次编辑而自动上架
                    apiInterface.setStatus(existing.getStatus() == null ? 0 : existing.getStatus());
                }
            } else {
                Integer requested = apiInterface.getStatus();
                int existingStatus = existing.getStatus() == null ? 0 : existing.getStatus();
                int finalStatus;
                if (requested != null && requested == 0 && existingStatus != 0) {
                    finalStatus = 0; // 作者下架（含撤回审核）
                } else {
                    finalStatus = existingStatus; // 其余请求一律保持现状（含内部接口自行上架）
                }
                apiInterface.setStatus(finalStatus);
            }
        }
        Result result = Result.ok(apiInterfaceMapper.updateById(apiInterface));

        // 进入待审核时清空上一次的驳回原因（updateById 忽略 null 字段，需 wrapper 显式置空）
        if (Integer.valueOf(2).equals(apiInterface.getStatus())) {
            apiInterfaceMapper.update(null, new LambdaUpdateWrapper<ApiInterface>()
                    .eq(ApiInterface::getId, existing.getId())
                    .set(ApiInterface::getReviewComment, null));
        }

        // urlType 由 2 改为内部类型时，显式清空残留的 externalUrl
        // （updateById 默认忽略 null 字段，需要单独 set null）
        if (existing.getUrlType() != null && existing.getUrlType() == 2
                && (newUrlType == null || newUrlType != 2)) {
            apiInterfaceMapper.update(null, new LambdaUpdateWrapper<ApiInterface>()
                    .eq(ApiInterface::getId, existing.getId())
                    .set(ApiInterface::getExternalUrl, null));
        }
        return result;
    }

    /**
     * 管理员审核外部接口：仅允许操作"待审核"(status=2)的记录。
     * approve=true → 上架(1)并清空审核意见；approve=false → 下架(0)并将驳回原因落库供发布者查看。
     */
    public Result review(Integer id, Boolean approve, String reason) {
        if (!isAdmin(SecurityContextHolder.getContext().getAuthentication())) {
            return Result.error(403, "仅管理员可审核");
        }
        if (id == null || approve == null) {
            return Result.error(400, "缺少参数 id/approve");
        }
        if (!approve && (reason == null || reason.isBlank())) {
            return Result.error(400, "驳回必须填写原因");
        }
        ApiInterface existing = apiInterfaceMapper.selectById(id);
        if (existing == null) {
            return Result.error(404, "接口不存在");
        }
        if (existing.getStatus() == null || existing.getStatus() != 2) {
            return Result.error(400, "该接口不在待审核状态");
        }
        apiInterfaceMapper.update(null, new LambdaUpdateWrapper<ApiInterface>()
                .eq(ApiInterface::getId, id)
                .set(ApiInterface::getStatus, approve ? 1 : 0)
                .set(ApiInterface::getReviewComment, approve ? null : reason.trim()));
        return Result.ok(approve ? "审核通过，已上架" : "已驳回：" + reason.trim());
    }

    /**
     * 作者重新提交审核（仅外部接口）：针对被驳回(0)或自行下架(0)的外部接口，
     * 重新进入待审核(2)队列。会重新校验外部地址；成功后清空上一次的驳回原因。
     * 编辑接口时改动了 url/urlType/externalUrl/method 也会自动回退待审核（见 update 的 securityChanged 分支），
     * 本方法用于"内容没改、直接重提"的场景。
     */
    public Result resubmit(Integer id) {
        ApiInterface existing = apiInterfaceMapper.selectById(id);
        if (existing == null || !canManage(existing.getAuthorId())) return Result.error(403, "无权操作该接口");
        if (existing.getUrlType() == null || existing.getUrlType() != 2) {
            return Result.error(400, "仅外部 URL 接口需要审核");
        }
        if (Integer.valueOf(1).equals(existing.getStatus())) {
            return Result.error(400, "接口已上架，无需重新提交审核");
        }
        if (Integer.valueOf(2).equals(existing.getStatus())) {
            return Result.error(400, "接口已在审核中，请耐心等待");
        }
        String urlError = ExternalUrlValidator.validate(existing.getExternalUrl());
        if (urlError != null) {
            return Result.error(400, "外部地址不合规，请先编辑修正：" + urlError);
        }
        apiInterfaceMapper.update(null, new LambdaUpdateWrapper<ApiInterface>()
                .eq(ApiInterface::getId, id)
                .set(ApiInterface::getStatus, 2)
                .set(ApiInterface::getReviewComment, null));
        return Result.ok("已重新提交审核");
    }

    public Result delete(Integer id) {
        ApiInterface existing = apiInterfaceMapper.selectById(id);
        if (existing == null || !canManage(existing.getAuthorId())) return Result.error(403, "无权删除该接口");
        return Result.ok(apiInterfaceMapper.deleteById(id));
    }

    private boolean canManage(Long ownerId) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) return false;
        return isAdmin(authentication) || (ownerId != null && ownerId.equals(currentUserId(authentication)));
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
    }

    private Long currentUserId(Authentication authentication) {
        return authentication != null && authentication.getPrincipal() instanceof Long
                ? (Long) authentication.getPrincipal() : null;
    }

    public Result selectPage(Integer pageNum, Integer pageSize, Integer status, Long authorId) {
        return selectPage(pageNum, pageSize, status, authorId, null);
    }

    public Result selectPage(Integer pageNum, Integer pageSize, Integer status, Long authorId, String keyword) {
        return selectPage(pageNum, pageSize, status, authorId, keyword, null);
    }

    /**
     * @param urlType 1=内部路径 2=外部URL。为 null 表示不筛选。
     *                管理端要能单独看一类：内部接口走网关直连后端、外部接口走出网代理，
     *                两条链路的排障方式完全不同。
     */
    public Result selectPage(Integer pageNum, Integer pageSize, Integer status, Long authorId,
                             String keyword, Integer urlType) {
        LambdaQueryWrapper<ApiInterface> wrapper = new LambdaQueryWrapper<>();
        if (status != null) {
            wrapper.eq(ApiInterface::getStatus, status);
        }
        if (authorId != null && authorId > 0) {
            wrapper.eq(ApiInterface::getAuthorId, authorId);
        }
        if (urlType != null) {
            wrapper.eq(ApiInterface::getUrlType, urlType);
        }
        if (keyword != null && !keyword.isBlank()) {
            wrapper.and(q -> q.like(ApiInterface::getName, keyword.trim())
                    .or().like(ApiInterface::getDescription, keyword.trim())
                    .or().like(ApiInterface::getUrl, keyword.trim()));
        }
        wrapper.orderByDesc(ApiInterface::getCreateTime);
        Page<ApiInterface> page = new Page<>(pageNum, pageSize);
        Page<ApiInterface> result = page(page, wrapper);
        maskSensitiveFields(result.getRecords());
        return Result.ok(result);
    }

    public Result getById(Integer id) {
        ApiInterface apiInterface = apiInterfaceMapper.selectById(id);
        if (apiInterface != null) {
            maskSensitiveFields(List.of(apiInterface));
        }
        return Result.ok(apiInterface);
    }

    /**
     * 源站地址与审核意见脱敏：仅作者本人与管理员可见。
     * 其他调用方拿到的 externalUrl 恒为 null——防绕过平台直调源站（躲计费、打源站）。
     */
    private void maskSensitiveFields(List<ApiInterface> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean admin = isAdmin(authentication);
        Long userId = currentUserId(authentication);
        for (ApiInterface item : items) {
            if (item == null) {
                continue;
            }
            boolean owner = userId != null && userId.equals(item.getAuthorId());
            if (!admin && !owner) {
                item.setExternalUrl(null);
                item.setReviewComment(null);
            }
        }
    }
}
