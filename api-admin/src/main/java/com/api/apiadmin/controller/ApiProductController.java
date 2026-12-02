package com.api.apiadmin.controller;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.ApiProduct;
import com.api.apiadmin.service.ApiProductService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/product")
public class ApiProductController {
    @Autowired
    private ApiProductService apiProductService;
    
    @RequestMapping("/insert")
    public Result insert(@RequestBody ApiProduct apiProduct) {
        return apiProductService.insert(apiProduct);
    }
    
    @RequestMapping("/update")
    public Result update(@RequestBody ApiProduct apiProduct) {
        return apiProductService.update(apiProduct);
    }
    
    @RequestMapping("/delete")
    public Result delete(@RequestParam("id") Integer id) {
        return apiProductService.delete(id);
    }
    
    /**
     * 套餐分页查询。
     *
     * @param interfaceId     按接口查它名下的所有套餐（管理端下拉筛选）
     * @param status          套餐自身上下架
     * @param interfaceStatus 所属接口是否有效：1=有效(status=1)，0=已失效（下架/待审核/草稿）。
     *                        挂在失效接口上的套餐在市面上点是错的，管理员需要能一次捞出来。
     */
    @RequestMapping("/selectPage")
    public Result selectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                            @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                            @RequestParam(value = "interfaceId", required = false) Long interfaceId,
                            @RequestParam(value = "status", required = false) Integer status,
                            @RequestParam(value = "interfaceStatus", required = false) Integer interfaceStatus) {
        return apiProductService.selectPage(pageNum, pageSize, interfaceId, status, interfaceStatus);
    }
    
    @RequestMapping("/updateStatus")
    public Result updateStatus(@RequestParam("id") Integer id, @RequestParam("status") Integer status) {
        return apiProductService.updateStatus(id, status);
    }

    /**
     * 批量统计各接口的套餐数（列表页展示用，替代前端逐行 N+1 查询）。
     * 请求体为接口 id 数组：[1,2,3] → { "1": 2, "2": 0, "3": 5 }
     */
    @PostMapping("/countByInterfaceIds")
    public Result countByInterfaceIds(@RequestBody(required = false) List<Long> interfaceIds) {
        return apiProductService.countByInterfaceIds(interfaceIds);
    }
}
