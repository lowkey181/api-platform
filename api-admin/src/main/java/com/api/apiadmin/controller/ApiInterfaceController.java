package com.api.apiadmin.controller;

import com.api.apiadmin.config.Result;
import com.api.apiadmin.entity.ApiInterface;
import com.api.apiadmin.entity.ApiInterfaceParam;
import com.api.apiadmin.service.ApiInterfaceParamService;
import com.api.apiadmin.service.ApiInterfaceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/apiInterface")
public class ApiInterfaceController {

    @Autowired
    private ApiInterfaceService apiInterfaceService;

    @Autowired
    private ApiInterfaceParamService apiInterfaceParamService;

    @RequestMapping("/insert")
    public Result insert(@RequestBody ApiInterface apiInterface) {
        return apiInterfaceService.insert(apiInterface);
    }

    @RequestMapping("/update")
    public Result update(@RequestBody ApiInterface apiInterface) {
        return apiInterfaceService.update(apiInterface);
    }

    @RequestMapping("/delete")
    public Result delete(@RequestParam Integer id) {
        return apiInterfaceService.delete(id);
    }

    /**
     * 管理员审核外部接口（urlType=2 上架前必经）。
     * approve=true 上架(status=1)；approve=false 驳回(status=0)，reason 必填并落库供发布者查看。
     */
    @PostMapping("/review")
    public Result review(@RequestParam Integer id,
                         @RequestParam Boolean approve,
                         @RequestParam(required = false) String reason) {
        return apiInterfaceService.review(id, approve, reason);
    }

    /**
     * 作者重新提交审核：被驳回/已下架的外部接口重新进入待审核(status=2)。
     */
    @PostMapping("/resubmit")
    public Result resubmit(@RequestParam Integer id) {
        return apiInterfaceService.resubmit(id);
    }

    @RequestMapping("/selectPage")
    public Result selectPage(@RequestParam(defaultValue = "1") Integer pageNum,
                             @RequestParam(defaultValue = "10") Integer pageSize,
                             @RequestParam(required = false) Integer status,
                             @RequestParam(required = false) Long authorId,
                             @RequestParam(required = false) String keyword,
                             @RequestParam(required = false) Integer urlType) {
        return apiInterfaceService.selectPage(pageNum, pageSize, status, authorId, keyword, urlType);
    }

    @GetMapping("/{id}")
    public Result getById(@PathVariable Integer id) {
        return apiInterfaceService.getById(id);
    }

    @GetMapping("/params/{interfaceId}")
    public Result getParams(@PathVariable Long interfaceId) {
        List<ApiInterfaceParam> requestParams = apiInterfaceParamService.getByInterfaceId(interfaceId, "request");
        List<ApiInterfaceParam> responseParams = apiInterfaceParamService.getByInterfaceId(interfaceId, "response");
        return Result.ok(Map.of(
                "requestParams", requestParams,
                "responseParams", responseParams
        ));
    }

    /**
     * 保存接口的一类参数，并返回 Service 的处理结果。
     *
     * @param paramType 参数类别；未传时从首条参数推断。清空参数时必须显式传入
     * @param params    参数列表；空列表表示清空该类别
     */
    @PostMapping("/params/{interfaceId}")
    public Result saveParams(@PathVariable Long interfaceId,
                             @RequestParam(value = "paramType", required = false) String paramType,
                             @RequestBody(required = false) List<ApiInterfaceParam> params) {
        String type = (paramType == null || paramType.isBlank()) ? null : paramType.trim();
        if (type == null && params != null && !params.isEmpty()) {
            type = params.get(0) == null ? null : params.get(0).getParamType();
        }
        return apiInterfaceParamService.saveParams(interfaceId, type, params);
    }
}
