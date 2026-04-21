package org.example.springboot.service;

import jakarta.annotation.Resource;
import org.example.springboot.util.RedisUtil;
import org.springframework.stereotype.Service;

import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * 验证码服务类
 */
@Service
public class VerificationCodeService {

    @Resource
    private RedisUtil redisUtil;

    private static final String CODE_KEY_PREFIX = "verification:code:";
    private static final long CODE_EXPIRE_TIME = 5; // 5分钟过期

    /**
     * 生成并保存验证码
     * @param type 验证码类型（phone/email）
     * @param target 目标（手机号/邮箱）
     * @return 验证码
     */
    public String generateCode(String type, String target) {
        // 生成6位随机验证码
        String code = String.format("%06d", new Random().nextInt(999999));
        
        // 构建缓存key
        String key = CODE_KEY_PREFIX + type + ":" + target;
        
        // 存入Redis，5分钟过期
        redisUtil.set(key, code, CODE_EXPIRE_TIME, TimeUnit.MINUTES);
        
        return code;
    }

    /**
     * 验证验证码
     * @param type 验证码类型（phone/email）
     * @param target 目标（手机号/邮箱）
     * @param code 用户输入的验证码
     * @return 是否验证通过
     */
    public boolean verifyCode(String type, String target, String code) {
        String key = CODE_KEY_PREFIX + type + ":" + target;
        Object storedCode = redisUtil.get(key);
        
        if (storedCode == null) {
            return false; // 验证码已过期或不存在
        }
        
        boolean isValid = storedCode.toString().equals(code);
        
        // 验证成功后删除验证码（一次性使用）
        if (isValid) {
            redisUtil.delete(key);
        }
        
        return isValid;
    }

    /**
     * 检查是否可以发送验证码（防止频繁发送）
     * @param type 验证码类型
     * @param target 目标
     * @return 是否可以发送
     */
    public boolean canSendCode(String type, String target) {
        String key = CODE_KEY_PREFIX + type + ":" + target + ":limit";
        Object limitValue = redisUtil.get(key);
        
        if (limitValue != null) {
            return false; // 还在限制时间内
        }
        
        // 设置限制时间（60秒内只能发送一次）
        redisUtil.set(key, "1", 60, TimeUnit.SECONDS);
        return true;
    }
}
