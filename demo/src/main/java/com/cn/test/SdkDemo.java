package com.cn.test;

import com.api.apigateway.client.ApiClient;

public class SdkDemo {
    public static void main(String[] args) {
        String result=test();
        System.out.println( result);
    }
    public static String test(){
        ApiClient client=new ApiClient("hTKv1UZyiFZz71x7lEfedu9H",
                "WXSSy6MsqVDhiA0Z3QA2B9sgaDbwQbJt",
                "http://localhost:8090"
        );
        String result=client.request("/api/demo/hello");
        return result;
    }



}
