package com.api.apiadmin.config;

import cn.hutool.core.util.StrUtil;
import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Properties;

/** 提供 Nacos ConfigService，用于发布网关配置；api-admin 本身从本地配置文件读取配置。 */
@Slf4j
@Configuration
public class NacosConfigServiceConfiguration {

    /** Nacos 默认命名空间别名，对应空 namespace ID。 */
    private static final String PUBLIC_NAMESPACE_ALIAS = "public";

    @Bean(destroyMethod = "shutDown")
    public ConfigService nacosConfigService(
            @Value("${spring.cloud.nacos.config.server-addr:localhost:8848}") String serverAddr,
            @Value("${spring.cloud.nacos.config.namespace:}") String namespace,
            @Value("${spring.cloud.nacos.config.username:${NACOS_USERNAME:}}") String username,
            @Value("${spring.cloud.nacos.config.password:${NACOS_PASSWORD:}}") String password)
            throws NacosException {

        Properties props = new Properties();
        props.put(PropertyKeyConst.SERVER_ADDR, StrUtil.trimToEmpty(serverAddr));

        String ns = StrUtil.trimToEmpty(namespace);
        boolean isPublic = PUBLIC_NAMESPACE_ALIAS.equalsIgnoreCase(ns);
        if (StrUtil.isNotBlank(ns) && !isPublic) {
            props.put(PropertyKeyConst.NAMESPACE, ns);
        }

        boolean authEnabled = StrUtil.isNotBlank(username);
        if (authEnabled) {
            props.put(PropertyKeyConst.USERNAME, StrUtil.trimToEmpty(username));
            props.put(PropertyKeyConst.PASSWORD, StrUtil.trimToEmpty(password));
        }

        log.info("初始化 Nacos ConfigService: serverAddr={}, namespace={}, authEnabled={}",
                StrUtil.trimToEmpty(serverAddr), isPublic ? "(public)" : ns, authEnabled);

        return NacosFactory.createConfigService(props);
    }
}
