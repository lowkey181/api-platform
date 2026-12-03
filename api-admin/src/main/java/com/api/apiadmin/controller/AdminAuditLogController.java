package com.api.apiadmin.controller;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.service.AdminAuditLogService;
import com.api.apiadmin.util.AuditMeta;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/adminAuditLog")
public class AdminAuditLogController {

    @Autowired
    private AdminAuditLogService adminAuditLogService;

    /**
     * 管理端操作审计分页查询。
     *
     * <p>审计记录只增不改，本控制器刻意不提供任何写接口 —— 包括删除。
     * 想清理由 DBA 直接操作，不进业务代码，避免留下「管理员可以抹掉自己操作痕迹」的口子。
     */
    @GetMapping("/admin/selectPage")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult adminSelectPage(@RequestParam(value = "pageNum", defaultValue = "1") Integer pageNum,
                                    @RequestParam(value = "pageSize", defaultValue = "20") Integer pageSize,
                                    @RequestParam(value = "role", required = false) String role,
                                    @RequestParam(value = "module", required = false) String module,
                                    @RequestParam(value = "result", required = false) Integer result,
                                    @RequestParam(value = "operatorId", required = false) Long operatorId,
                                    @RequestParam(value = "keyword", required = false) String keyword,
                                    @RequestParam(value = "startDate", required = false) String startDate,
                                    @RequestParam(value = "endDate", required = false) String endDate) {
        return adminAuditLogService.adminSelectPage(pageNum, pageSize, role, module, result,
                operatorId, keyword, startDate, endDate);
    }

    /** 模块下拉选项，与后端模块推导同源 */
    @GetMapping("/admin/modules")
    @PreAuthorize("hasRole('ADMIN')")
    public SaResult modules() {
        return SaResult.ok().setData(AuditMeta.knownModules());
    }
}
