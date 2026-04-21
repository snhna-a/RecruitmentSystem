package org.example.springboot.service;

import jakarta.annotation.Resource;
import org.example.springboot.util.RedisUtil;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * Token黑名单服务类
 */
@Service
public class TokenBlacklistService {

    @Resource
    private RedisUtil redisUtil;

    private static final String BLACKLIST_KEY_PREFIX = "token:blacklist:";

    /**
     * 将Token加入黑名单
     * @param token JWT Token
     * @param expiration 过期时间（秒）
     */
    public void addToBlacklist(String token, long expiration) {
        String key = BLACKLIST_KEY_PREFIX + token;
        // 使用Token的剩余有效期作为缓存过期时间
        redisUtil.set(key, "1", expiration, TimeUnit.SECONDS);
    }

    /**
     * 检查Token是否在黑名单中
     * @param token JWT Token
     * @return 是否在黑名单中
     */
    public boolean isInBlacklist(String token) {
        String key = BLACKLIST_KEY_PREFIX + token;
        return redisUtil.hasKey(key);
    }

    /**
     * 从黑名单中移除Token
     * @param token JWT Token
     */
    public void removeFromBlacklist(String token) {
        String key = BLACKLIST_KEY_PREFIX + token;
        redisUtil.delete(key);
    }
}
