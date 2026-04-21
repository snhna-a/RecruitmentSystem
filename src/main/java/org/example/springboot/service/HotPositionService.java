package org.example.springboot.service;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.springboot.entity.Position;
import org.example.springboot.mapper.PositionMapper;
import org.example.springboot.util.RedisUtil;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 热门职位服务
 */
@Slf4j
@Service
public class HotPositionService {

    @Resource
    private RedisUtil redisUtil;

    @Resource
    private PositionMapper positionMapper;

    // Redis Key前缀
    private static final String HOT_POSITION_DAILY = "position:hot:daily";
    private static final String HOT_POSITION_WEEKLY = "position:hot:weekly";
    private static final String HOT_POSITION_MONTHLY = "position:hot:monthly";

    /**
     * 记录职位浏览（增加热度分数）
     *
     * @param positionId 职位ID
     */
    public void recordView(Long positionId) {
        if (positionId == null) {
            return;
        }

        try {
            // 浏览次数权重为1
            redisUtil.zIncrementScore(HOT_POSITION_DAILY, positionId, 1.0);
            redisUtil.zIncrementScore(HOT_POSITION_WEEKLY, positionId, 1.0);
            redisUtil.zIncrementScore(HOT_POSITION_MONTHLY, positionId, 1.0);

            log.debug("职位浏览热度+1, 职位ID: {}", positionId);
        } catch (Exception e) {
            log.error("记录职位浏览失败", e);
            // 不影响主流程，只记录日志
        }
    }

    /**
     * 记录职位投递（增加热度分数）
     *
     * @param positionId 职位ID
     */
    public void recordApplication(Long positionId) {
        if (positionId == null) {
            return;
        }

        try {
            // 投递次数权重为5（比浏览更重要）
            redisUtil.zIncrementScore(HOT_POSITION_DAILY, positionId, 5.0);
            redisUtil.zIncrementScore(HOT_POSITION_WEEKLY, positionId, 5.0);
            redisUtil.zIncrementScore(HOT_POSITION_MONTHLY, positionId, 5.0);

            log.debug("职位投递热度+5, 职位ID: {}", positionId);
        } catch (Exception e) {
            log.error("记录职位投递失败", e);
        }
    }

    /**
     * 获取热门职位列表
     *
     * @param timeRange 时间范围: daily/weekly/monthly
     * @param topN 返回前N个
     * @return 热门职位列表（包含热度分数）
     */
    public List<Map<String, Object>> getHotPositions(String timeRange, int topN) {
        String key = getHotKey(timeRange);

        // 从ZSet中获取TOP N（带分数）
        Set<ZSetOperations.TypedTuple<Object>> tuples =
                redisUtil.zReverseRangeWithScores(key, 0, topN - 1);

        if (tuples == null || tuples.isEmpty()) {
            return Collections.emptyList();
        }

        // 提取职位ID列表
        List<Long> positionIds = tuples.stream()
                .map(tuple -> ((Number) tuple.getValue()).longValue())
                .collect(Collectors.toList());

        // 批量查询职位详情
        List<Position> positions = positionMapper.selectBatchIds(positionIds);

        // 构建结果Map（职位信息 + 热度分数）
        Map<Long, Position> positionMap = positions.stream()
                .collect(Collectors.toMap(Position::getId, p -> p));

        List<Map<String, Object>> result = new ArrayList<>();
        int rank = 1;
        for (ZSetOperations.TypedTuple<Object> tuple : tuples) {
            Long positionId = ((Number) tuple.getValue()).longValue();
            Double score = tuple.getScore();
            Position position = positionMap.get(positionId);

            if (position != null) {
                Map<String, Object> item = new HashMap<>();
                item.put("rank", rank++);
                item.put("positionId", positionId);
                item.put("positionName", position.getPositionName());
                item.put("companyName", position.getCompanyName());
                item.put("salaryMin", position.getSalaryMin());
                item.put("salaryMax", position.getSalaryMax());
                item.put("workAddress", position.getWorkAddress());
                item.put("positionType", position.getPositionType());
                item.put("hotScore", score != null ? score.intValue() : 0);
                item.put("isHot", true); // 标记为热门职位

                result.add(item);
            }
        }

        return result;
    }

    /**
     * 检查职位是否为热门职位
     *
     * @param positionId 职位ID
     * @param timeRange 时间范围
     * @param threshold 热度阈值（超过此值认为是热门）
     * @return 是否热门
     */
    public boolean isHotPosition(Long positionId, String timeRange, int threshold) {
        String key = getHotKey(timeRange);
        Double score = redisUtil.zScore(key, positionId);
        return score != null && score >= threshold;
    }

    /**
     * 获取职位的热度分数
     *
     * @param positionId 职位ID
     * @param timeRange 时间范围
     * @return 热度分数
     */
    public int getHotScore(Long positionId, String timeRange) {
        String key = getHotKey(timeRange);
        Double score = redisUtil.zScore(key, positionId);
        return score != null ? score.intValue() : 0;
    }

    /**
     * 定时任务：每天凌晨清空今日热门
     * cron表达式：0 0 0 * * ? （每天0点执行）
     */
    @Scheduled(cron = "0 0 0 * * ?")
    public void clearDailyHotPositions() {
        log.info("开始清空今日热门职位");
        redisUtil.delete(HOT_POSITION_DAILY);
        log.info("今日热门职位已清空");
    }

    /**
     * 定时任务：每周一凌晨清空本周热门
     * cron表达式：0 0 0 ? * MON （每周一0点执行）
     */
    @Scheduled(cron = "0 0 0 ? * MON")
    public void clearWeeklyHotPositions() {
        log.info("开始清空本周热门职位");
        redisUtil.delete(HOT_POSITION_WEEKLY);
        log.info("本周热门职位已清空");
    }

    /**
     * 定时任务：每月1号凌晨清空本月热门
     * cron表达式：0 0 0 1 * ? （每月1号0点执行）
     */
    @Scheduled(cron = "0 0 0 1 * ?")
    public void clearMonthlyHotPositions() {
        log.info("开始清空本月热门职位");
        redisUtil.delete(HOT_POSITION_MONTHLY);
        log.info("本月热门职位已清空");
    }

    /**
     * 根据时间范围获取对应的Redis Key
     */
    private String getHotKey(String timeRange) {
        if ("weekly".equalsIgnoreCase(timeRange)) {
            return HOT_POSITION_WEEKLY;
        } else if ("monthly".equalsIgnoreCase(timeRange)) {
            return HOT_POSITION_MONTHLY;
        } else {
            // 默认返回今日热门
            return HOT_POSITION_DAILY;
        }
    }
}