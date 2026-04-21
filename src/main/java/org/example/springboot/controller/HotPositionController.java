package org.example.springboot.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.example.springboot.common.Result;
import org.example.springboot.service.HotPositionService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 热门职位控制器
 */
@Tag(name = "热门职位")
@RestController
@RequestMapping("/position/hot")
public class HotPositionController {

    @Resource
    private HotPositionService hotPositionService;

    /**
     * 获取热门职位列表
     *
     * @param timeRange 时间范围: daily(今日)/weekly(本周)/monthly(本月)，默认daily
     * @param topN 返回前N个，默认10
     * @return 热门职位列表
     */
    @Operation(summary = "获取热门职位列表")
    @GetMapping("/list")
    public Result<List<Map<String, Object>>> getHotPositions(
            @Parameter(description = "时间范围: daily/weekly/monthly")
            @RequestParam(defaultValue = "daily") String timeRange,
            @Parameter(description = "返回前N个")
            @RequestParam(defaultValue = "10") Integer topN) {

        // 限制topN范围
        if (topN <= 0 || topN > 100) {
            topN = 10;
        }

        List<Map<String, Object>> hotPositions = hotPositionService.getHotPositions(timeRange, topN);
        return Result.success(hotPositions);
    }

    /**
     * 检查职位是否为热门
     *
     * @param positionId 职位ID
     * @param timeRange 时间范围
     * @param threshold 热度阈值，默认50
     * @return 是否热门
     */
    @Operation(summary = "检查职位是否为热门")
    @GetMapping("/check/{positionId}")
    public Result<Boolean> checkHotPosition(
            @PathVariable Long positionId,
            @RequestParam(defaultValue = "daily") String timeRange,
            @RequestParam(defaultValue = "50") Integer threshold) {

        boolean isHot = hotPositionService.isHotPosition(positionId, timeRange, threshold);
        return Result.success(isHot);
    }

    /**
     * 获取职位热度分数
     *
     * @param positionId 职位ID
     * @param timeRange 时间范围
     * @return 热度分数
     */
    @Operation(summary = "获取职位热度分数")
    @GetMapping("/score/{positionId}")
    public Result<Integer> getHotScore(
            @PathVariable Long positionId,
            @RequestParam(defaultValue = "daily") String timeRange) {

        int score = hotPositionService.getHotScore(positionId, timeRange);
        return Result.success(score);
    }
}