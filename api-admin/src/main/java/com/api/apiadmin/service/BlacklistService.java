package com.api.apiadmin.service;

import com.api.apiadmin.config.SaResult;
import com.api.apiadmin.entity.Blacklist;
import com.api.apiadmin.mapper.BlacklistMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class BlacklistService extends ServiceImpl<BlacklistMapper, Blacklist> {
    @Autowired
    private BlacklistMapper blacklistMapper;
    @Autowired
    private RedisTemplate<String,String> redisTemplate;
    private static final String BLACKLIST_IP_KEY = "blacklist:ip:";
    private static final String BLACKLIST_ACCESS_KEY = "blacklist:accessKey:";
    private static final String BLACKLIST_INIT_KEY = "blacklist:initialized";

    public void redisAddIpAccess() {
        MPJLambdaWrapper<Blacklist> wrapper = new MPJLambdaWrapper<Blacklist>()
                .select(Blacklist::getIp)
                .eq(Blacklist::getStatus, 1);
        List<Blacklist> listIp = list(wrapper);
        for (Blacklist blacklist : listIp) {
            if (blacklist != null && blacklist.getIp() != null) {
                redisTemplate.opsForValue().set(BLACKLIST_IP_KEY + blacklist.getIp(), "1");
            }
        }
        MPJLambdaWrapper<Blacklist> wrapper1 = new MPJLambdaWrapper<Blacklist>()
                .select(Blacklist::getAccessKey)
                .eq(Blacklist::getStatus, 1);
        List<Blacklist> listAccess = list(wrapper1);
        // 注意：IP 型黑名单的 access_key 恒为 NULL，不能无脑拼接 key，否则 NPE。
        // MPJ 在只查 access_key 且该列为 NULL 时可能返回 null 实体，两种 null 都要防。
        for (Blacklist blacklist : listAccess) {
            if (blacklist != null && blacklist.getAccessKey() != null) {
                redisTemplate.opsForValue().set(BLACKLIST_ACCESS_KEY + blacklist.getAccessKey(), "1");
            }
        }
        redisTemplate.opsForValue().set(BLACKLIST_INIT_KEY, "1");
        SaResult.ok().setData(list(wrapper));
    }
    public SaResult addBlacklist(Blacklist blacklist) {
        if (blacklist.getIp() == null && blacklist.getAccessKey() == null) {
            return SaResult.error("IP和accessKey不能同时为空");
        }
        if (blacklist.getIp()!= null && blacklist.getAccessKey() != null) {
            return SaResult.error("IP和accessKey不能同时存在");
        }
        if (blacklist.getIp() != null) {
            if (redisTemplate.opsForValue().get(BLACKLIST_IP_KEY + blacklist.getIp()) != null) {
                return SaResult.error("IP已存在");
            }
            redisTemplate.opsForValue().set(BLACKLIST_IP_KEY + blacklist.getIp(), "1");
        }else {
            if (redisTemplate.opsForValue().get(BLACKLIST_ACCESS_KEY + blacklist.getAccessKey()) != null) {
                return SaResult.error("accessKey已存在");
            }
            redisTemplate.opsForValue().set(BLACKLIST_ACCESS_KEY + blacklist.getAccessKey(), "1");
        }
        blacklist.setStatus(1);
        boolean save = save(blacklist);

        if (save) {
            return SaResult.ok("添加成功");
        }
        return SaResult.error("添加失败");
    }
    public SaResult deleteBlacklist(Long id) {
        Blacklist existing = getById(id);
        if (existing == null) {
            return SaResult.error("黑名单不存在");
        }
        // 精确删除该条对应的 Redis key（避免误删整类 key）
        removeBlacklistRedisKey(existing);
        boolean removeById = removeById(id);
        if (removeById) {
            // 从 DB 全量重建，已删除的条目不会重新写入 Redis
            redisAddIpAccess();
            return SaResult.ok("删除成功");
        }
        return SaResult.error("删除失败");
    }
    public SaResult updateBlacklist(Blacklist blacklist) {
        Blacklist existing = getById(blacklist.getId());
        boolean updateById = updateById(blacklist);
        if (updateById) {
            // 删除旧 key（ip / accessKey 可能已被修改）
            if (existing != null) {
                removeBlacklistRedisKey(existing);
            }
            // 从 DB 全量重建，确保 Redis 与最新状态一致
            redisAddIpAccess();
            return SaResult.ok("修改成功");
        }
        return SaResult.error("修改失败");
    }

    /**
     * 精确删除单条黑名单在 Redis 中的 key
     */
    private void removeBlacklistRedisKey(Blacklist blacklist) {
        if (blacklist.getIp() != null) {
            redisTemplate.delete(BLACKLIST_IP_KEY + blacklist.getIp());
        } else if (blacklist.getAccessKey() != null) {
            redisTemplate.delete(BLACKLIST_ACCESS_KEY + blacklist.getAccessKey());
        }
    }
    public SaResult getPage(Integer pageNum, Integer pageSize,Integer status) {
        if (redisTemplate.opsForValue().get(BLACKLIST_INIT_KEY) == null) {
            redisAddIpAccess();
        }
        MPJLambdaWrapper<Blacklist> wrapper = new MPJLambdaWrapper<Blacklist>()
                .select(Blacklist::getId, Blacklist::getAccessKey, Blacklist::getIp, Blacklist::getReason, Blacklist::getStatus)
                .select(Blacklist::getCreateTime)
                .eq(Blacklist::getStatus, status);
        Page<Blacklist> page = new Page<>(pageNum, pageSize);
        Page<Blacklist> pageResult = blacklistMapper.selectJoinPage(page, Blacklist.class, wrapper);
        return SaResult.ok().setData(pageResult);
    }


}
