package com.api.apiadmin.controller;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.service.ApiInterfaceParamService;
import jakarta.annotation.Resource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/apiInterfaceParam")
public class ApiInterfaceParamController {

    @Resource
    private ApiInterfaceParamService apiInterfaceParamService;

    /**
     * 分页查询接口参数定义。
     * 写操作统一通过 {@code /apiInterface/params/{id}} 执行并校验接口归属。
     */
    @GetMapping("/admin/selectPage")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult adminSelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                    @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                                    @RequestParam(value = "interfaceId", required = false) Long interfaceId,
                                    @RequestParam(value = "paramType", required = false) String paramType,
                                    @RequestParam(value = "keyword", required = false) String keyword) {
        return apiInterfaceParamService.adminSelectPage(pageNum, pageSize, interfaceId, paramType, keyword);
    }
}
