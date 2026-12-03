package com.api.apiadmin.service;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.ApiInterfaceParam;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.api.apiadmin.mapper.ApiInterfaceParamMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.toolkit.JoinWrappers;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import jakarta.annotation.Resource;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Service
public class ApiInterfaceParamService extends ServiceImpl<ApiInterfaceParamMapper, ApiInterfaceParam> {

    /** 支持的参数类别。 */
    private static final Set<String> PARAM_TYPES = Set.of("request", "response");

    /** 支持的参数类型，同时用于生成 Agent 工具的 JSON Schema。 */
    private static final Set<String> DATA_TYPES =
            Set.of("string", "integer", "number", "boolean", "object", "array", "file", "date");

    private static final int MAX_NAME_LEN = 64;
    private static final int MAX_TEXT_LEN = 512;

    @Resource
    private ApiInterfaceParamMapper paramMapper;

    @Resource
    private ApiInterfaceMapper apiInterfaceMapper;

    public List<ApiInterfaceParam> getByInterfaceId(Long interfaceId, String paramType) {
        LambdaQueryWrapper<ApiInterfaceParam> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ApiInterfaceParam::getInterfaceId, interfaceId)
               .eq(ApiInterfaceParam::getParamType, paramType)
               .orderByAsc(ApiInterfaceParam::getSortOrder)
               .orderByAsc(ApiInterfaceParam::getId);
        return paramMapper.selectList(wrapper);
    }

    /**
     * 在事务中替换接口的一类参数。空列表表示清空该类别，所有记录统一使用指定的参数类型。
     *
     * @param paramType 参数类别，支持 request 或 response
     * @param params    参数列表；为空时清空该类别
     */
    @Transactional(rollbackFor = Exception.class)
    public Result saveParams(Long interfaceId, String paramType, List<ApiInterfaceParam> params) {
        if (interfaceId == null) return Result.error(400, "缺少接口ID");
        if (paramType == null || !PARAM_TYPES.contains(paramType)) {
            return Result.error(400, "参数类型必须是 request 或 response");
        }

        ApiInterface api = apiInterfaceMapper.selectById(interfaceId);
        if (api == null) return Result.error(404, "接口不存在");
        if (!canManage(api.getAuthorId())) return Result.error(403, "无权修改该接口的参数");

        List<ApiInterfaceParam> list = params == null ? List.of() : params;
        for (int i = 0; i < list.size(); i++) {
            ApiInterfaceParam p = list.get(i);
            if (p == null) return Result.error(400, "第 " + (i + 1) + " 个参数为空");
            String error = validate(p, i + 1);
            if (error != null) return Result.error(400, error);

            // 服务端生成或维护的字段不接受客户端值。
            p.setId(null);
            p.setInterfaceId(interfaceId);
            p.setParamType(paramType);
            if (p.getSortOrder() == null) p.setSortOrder(i);
            if (p.getParentId() == null) p.setParentId(0L);
            if (p.getRequired() == null) p.setRequired(0);
            p.setCreatedAt(null);
            p.setUpdatedAt(null);
        }

        paramMapper.delete(new LambdaQueryWrapper<ApiInterfaceParam>()
                .eq(ApiInterfaceParam::getInterfaceId, interfaceId)
                .eq(ApiInterfaceParam::getParamType, paramType));
        for (ApiInterfaceParam p : list) {
            paramMapper.insert(p);
        }
        return Result.ok("参数保存成功");
    }

    /** 校验单条参数；返回 null 表示通过。 */
    private String validate(ApiInterfaceParam p, int index) {
        String name = p.getParamName() == null ? "" : p.getParamName().trim();
        if (name.isEmpty()) return "第 " + index + " 个参数缺少名称";
        if (name.length() > MAX_NAME_LEN) return "第 " + index + " 个参数名超过 " + MAX_NAME_LEN + " 字符";
        p.setParamName(name);

        String dataType = p.getDataType() == null ? "" : p.getDataType().trim().toLowerCase();
        if (dataType.isEmpty()) {
            dataType = "string"; // 未指定类型时按字符串处理。
        }
        if (!DATA_TYPES.contains(dataType)) {
            return "第 " + index + " 个参数类型不合法：" + dataType + "（允许 " + String.join("/", DATA_TYPES) + "）";
        }
        p.setDataType(dataType);

        p.setDescription(truncate(p.getDescription()));
        p.setExample(truncate(p.getExample()));
        p.setDefaultVal(truncate(p.getDefaultVal()));
        return null;
    }

    private String truncate(String value) {
        if (value == null) return null;
        String v = value.trim();
        return v.length() > MAX_TEXT_LEN ? v.substring(0, MAX_TEXT_LEN) : v;
    }

    /**
     * 分页查询接口参数定义，支持按接口、参数类型和关键词筛选。
     */
    public SaResult adminSelectPage(Integer pageNum, Integer pageSize, Long interfaceId,
                                    String paramType, String keyword) {
        String normalizedType = paramType == null ? null : paramType.trim();
        MPJLambdaWrapper<ApiInterfaceParam> wrapper = JoinWrappers.lambda(ApiInterfaceParam.class)
                .selectAll(ApiInterfaceParam.class)
                .selectAs(ApiInterface::getName, ApiInterfaceParam::getInterfaceName)
                .leftJoin(ApiInterface.class, ApiInterface::getId, ApiInterfaceParam::getInterfaceId)
                .eq(interfaceId != null, ApiInterfaceParam::getInterfaceId, interfaceId)
                .eq(normalizedType != null && !normalizedType.isEmpty(),
                        ApiInterfaceParam::getParamType, normalizedType)
                .and(keyword != null && !keyword.isBlank(), w -> w
                        .like(ApiInterfaceParam::getParamName, keyword.trim())
                        .or().like(ApiInterfaceParam::getDescription, keyword.trim())
                        .or().like(ApiInterface::getName, keyword.trim()))
                .orderByAsc(ApiInterfaceParam::getInterfaceId)
                .orderByAsc(ApiInterfaceParam::getParamType)
                .orderByAsc(ApiInterfaceParam::getSortOrder)
                .orderByAsc(ApiInterfaceParam::getId);

        Page<ApiInterfaceParam> page = new Page<>(pageNum, pageSize);
        return SaResult.ok().setData(paramMapper.selectJoinPage(page, ApiInterfaceParam.class, wrapper));
    }

    /** 判断当前用户是否为接口作者或管理员。 */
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
}
