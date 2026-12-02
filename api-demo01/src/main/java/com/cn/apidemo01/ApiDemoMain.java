package com.cn.apidemo01;

import com.api.platform.ApiClient;

public class ApiDemoMain {
    public static void main(String[] args) {
        ApiClient client=new ApiClient(
                "hTKv1UZyiFZz71x7lEfedu9H",
                "WXSSy6MsqVDhiA0Z3QA2B9sgaDbwQbJt",
                "http://localhost:8090"
        );
        var req=client.get("/api/demo/hello");
        System.out.println(req.body());
    }
}
