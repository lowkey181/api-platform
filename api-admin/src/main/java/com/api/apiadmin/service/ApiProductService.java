package com.api.apiadmin.service;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.ApiProduct;
import com.api.apiadmin.mapper.ApiProductMapper;
import com.api.apiadmin.mapper.ApiInterfaceMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.toolkit.JoinWrappers;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.api.apiadmin.entity.ApiInterface;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class ApiProductService extends ServiceImpl<ApiProductMapper, ApiProduct> {
    /** 单次批量统计的接口数上限：防止超长 IN 语句拖垮数据库。 */
    private static final int MAX_COUNT_IDS = 200;

    @Autowired
    private ApiProductMapper apiProductMapper;
    @Autowired
    private ApiInterfaceMapper apiInterfaceMapper;

    public Result insert(ApiProduct apiProduct){
        if (apiProduct.getInterfaceId() == null || apiProduct.getProductName() == null
                || apiProduct.getProductName().isBlank() || apiProduct.getCallCount() == null
                || apiProduct.getCallCount() <= 0 || apiProduct.getPrice() == null
                || apiProduct.getPrice().signum() < 0 || apiProduct.getDays() == null
                || apiProduct.getDays() < 0) {
            return Result.error("套餐参数不合法");
        }
        if (!canManageInterface(apiProduct.getInterfaceId())) return Result.error(403, "无权管理该接口套餐");
        apiProductMapper.insert(apiProduct);
        return Result.ok("新增成功");
    }
    
    public Result update(ApiProduct apiProduct){
        ApiProduct existing = apiProduct.getId() == null ? null : apiProductMapper.selectById(apiProduct.getId());
        if (existing == null || !canManageInterface(existing.getInterfaceId())) return Result.error(403, "无权修改该套餐");
        if (apiProduct.getCallCount() != null && apiProduct.getCallCount() <= 0) return Result.error("调用次数必须大于0");
        if (apiProduct.getPrice() != null && apiProduct.getPrice().signum() < 0) return Result.error("价格不能为负数");
        if (apiProduct.getDays() != null && apiProduct.getDays() < 0) return Result.error("有效天数不能为负数");
        apiProduct.setInterfaceId(existing.getInterfaceId());
        apiProductMapper.updateById(apiProduct);
        return Result.ok("更新成功");
    }
    
    public Result delete(Integer id){
        ApiProduct existing = apiProductMapper.selectById(id);
        if (existing == null || !canManageInterface(existing.getInterfaceId())) return Result.error(403, "无权删除该套餐");
        apiProductMapper.deleteById(id);
        return Result.ok("删除成功");
    }
    
    public Result selectPage(Integer pageNum, Integer pageSize, Long interfaceId, Integer status){
        return selectPage(pageNum, pageSize, interfaceId, status, null);
    }

    /**
     * 分页查询套餐，可按接口和接口状态筛选。
     *
     * @param interfaceStatus 1=只查接口仍有效(status=1)的套餐；0=只查接口已失效的套餐；null=不筛选
     */
    public Result selectPage(Integer pageNum, Integer pageSize, Long interfaceId, Integer status, Integer interfaceStatus){
        MPJLambdaWrapper<ApiProduct> wrapper = JoinWrappers.lambda(ApiProduct.class)
                .selectAll(ApiProduct.class)
                .selectAs(ApiInterface::getName, ApiProduct::getInterfaceName)
                .selectAs(ApiInterface::getStatus, ApiProduct::getInterfaceStatus)
                .leftJoin(ApiInterface.class, ApiInterface::getId, ApiProduct::getInterfaceId)
                .eq(interfaceId != null, ApiProduct::getInterfaceId, interfaceId)
                .eq(status != null, ApiProduct::getStatus, status)
                .orderByDesc(ApiProduct::getCreateTime);

        if (interfaceStatus != null && interfaceStatus == 1) {
            wrapper.eq(ApiInterface::getStatus, 1);
        } else if (interfaceStatus != null) {
            // 0 下架/被驳回、2 待审核、3 草稿 —— 对用户来说都不可用，统一当作失效
            wrapper.ne(ApiInterface::getStatus, 1);
        }

        Page<ApiProduct> page = new Page<>(pageNum, pageSize);
        Page<ApiProduct> result = apiProductMapper.selectJoinPage(page, ApiProduct.class, wrapper);
        return Result.ok(result);
    }
    
    // 更新上下架状态
    public Result updateStatus(Integer id, Integer status){
        ApiProduct existing = apiProductMapper.selectById(id);
        if (existing == null || !canManageInterface(existing.getInterfaceId())) return Result.error(403, "无权修改该套餐");
        if (status == null || (status != 0 && status != 1)) return Result.error("状态不合法");
        ApiProduct apiProduct = new ApiProduct();
        apiProduct.setId(Long.valueOf(id));
        apiProduct.setStatus(status);
        apiProductMapper.updateById(apiProduct);
        return Result.ok("状态更新成功");
    }
    
    public Long getCallCountById(Long id){
        ApiProduct apiProduct = apiProductMapper.selectById(id);
        return apiProduct == null ? null : apiProduct.getCallCount();
    }

    /**
     * 批量统计多个接口各自有多少个套餐。
     *
     * 「我发布的接口」列表需要展示每行的套餐数，逐行调 selectPage 是典型的 N+1
     * （每页 10 行 = 11 次请求，页码越大越慢）。这里用一条 IN 查询聚合，
     * 前端只需在列表加载完后补一次请求。
     *
     * @param interfaceIds 接口 id 列表（会自动去重、过滤 null，并限制规模）
     * @return Map&lt;interfaceId, 套餐数&gt;，入参里的每个 id 都会有值（无套餐则为 0）
     */
    public Result countByInterfaceIds(List<Long> interfaceIds) {
        if (interfaceIds == null || interfaceIds.isEmpty()) {
            return Result.ok(new LinkedHashMap<String, Long>());
        }
        List<Long> ids = interfaceIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .limit(MAX_COUNT_IDS)
                .toList();
        if (ids.isEmpty()) {
            return Result.ok(new LinkedHashMap<String, Long>());
        }

        // 先给每个 id 兜 0，前端就不需要自己处理"查不到"的情况
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Long id : ids) {
            counts.put(String.valueOf(id), 0L);
        }
        // 只取 interface_id 一列，避免把套餐正文都拉回来
        List<ApiProduct> products = list(new LambdaQueryWrapper<ApiProduct>()
                .select(ApiProduct::getInterfaceId)
                .in(ApiProduct::getInterfaceId, ids));
        for (ApiProduct product : products) {
            if (product.getInterfaceId() == null) {
                continue;
            }
            String key = String.valueOf(product.getInterfaceId());
            counts.merge(key, 1L, Long::sum);
        }
        return Result.ok(counts);
    }

    private boolean canManageInterface(Long interfaceId) {
        ApiInterface apiInterface = interfaceId == null ? null : apiInterfaceMapper.selectById(interfaceId);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (apiInterface == null || authentication == null || !authentication.isAuthenticated()) return false;
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        Long userId = authentication.getPrincipal() instanceof Long ? (Long) authentication.getPrincipal() : null;
        return admin || (userId != null && userId.equals(apiInterface.getAuthorId()));
    }
}
