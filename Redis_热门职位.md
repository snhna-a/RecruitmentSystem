# Redis 热门职位与分布式锁实现方案

## 📋 功能概述

本文档详细说明如何在校园招聘系统中实现以下两个核心功能：

1. **热门职位缓存**：基于Redis ZSet实现热门职位排行榜，记录职位浏览次数/投递次数
2. **分布式锁**：防止并发场景下的数据不一致问题（如重复投递、库存超卖等）

---

## 🎯 一、热门职位功能实现

### 1.1 业务需求分析

#### 核心功能点
- ✅ 记录职位被浏览的次数
- ✅ 记录职位被投递的次数
- ✅ 支持按热度排序获取TOP N职位
- ✅ 支持按时间维度统计（今日热门、本周热门、本月热门）
- ✅ 前端展示热门职位标签（🔥）

#### 技术选型
- **数据结构**: Redis ZSet（有序集合）
- **Key设计**: `position:hot:{timeRange}` 
  - `position:hot:daily` - 今日热门
  - `position:hot:weekly` - 本周热门
  - `position:hot:monthly` - 本月热门
- **Score**: 综合热度分数 = 浏览次数 × 1 + 投递次数 × 5
- **过期策略**: 
  - 今日热门：每天凌晨清空
  - 本周热门：每周一凌晨清空
  - 本月热门：每月1号凌晨清空

---

### 1.2 后端实现

#### 步骤1: 扩展RedisUtil工具类

**文件**: `src/main/java/org/example/springboot/util/RedisUtil.java`

在现有RedisUtil类中添加以下方法：

```java
/**
 * ZSet添加成员并增加分数（用于累加热度）
 */
public Double zIncrementScore(String key, Object value, double delta) {
    return redisTemplate.opsForZSet().incrementScore(key, value, delta);
}

/**
 * ZSet获取指定范围的成员（按分数降序）
 */
public Set<Object> zReverseRangeWithScores(String key, long start, long end) {
    return redisTemplate.opsForZSet().reverseRangeWithScores(key, start, end);
}

/**
 * ZSet获取成员的分数
 */
public Double zScore(String key, Object value) {
    return redisTemplate.opsForZSet().score(key, value);
}

/**
 * ZSet删除成员
 */
public Long zRemove(String key, Object... values) {
    return redisTemplate.opsForZSet().remove(key, values);
}

/**
 * 获取ZSet的成员数量
 */
public Long zSize(String key) {
    return redisTemplate.opsForZSet().size(key);
}

/**
 * 获取ZSet中指定分数范围的成员数量
 */
public Long zCount(String key, double min, double max) {
    return redisTemplate.opsForZSet().count(key, min, max);
}
```

---

#### 步骤2: 创建热门职位服务类

**文件**: `src/main/java/org/example/springboot/service/HotPositionService.java`

```java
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
```

---

#### 步骤3: 修改PositionService集成热门职位

**文件**: `src/main/java/org/example/springboot/service/PositionService.java`

在PositionService类中添加依赖注入和方法调用：

```java
// 在类顶部添加依赖注入
@Resource
private HotPositionService hotPositionService;
```

修改`getPositionDetail`方法，记录浏览次数：

```java
/**
 * 获取职位详情（带缓存）
 * @param id 职位ID
 * @return 职位详情
 */
public Position getPositionDetail(Long id) {
    // 构建缓存key
    String cacheKey = "position:detail:" + id;
    
    // 尝试从缓存获取
    Object cachedData = redisUtil.get(cacheKey);
    if (cachedData != null) {
        log.info("从缓存获取职位详情: {}", cacheKey);
        Position position = (Position) cachedData;
        
        // 异步记录浏览热度（不阻塞响应）
        hotPositionService.recordView(id);
        
        return position;
    }
    
    // 查询职位信息
    Position position = positionMapper.selectById(id);
    if (position == null) {
        throw new ServiceException("职位不存在");
    }
    
    // 填充企业信息
    fillCompanyInfo(List.of(position));
    
    // 存入缓存，过期时间1小时
    redisUtil.set(cacheKey, position, 1, TimeUnit.HOURS);
    log.info("职位详情已缓存: {}", cacheKey);
    
    // 记录浏览热度
    hotPositionService.recordView(id);
    
    return position;
}
```

---

#### 步骤4: 修改ApplicationService集成投递热度

**文件**: `src/main/java/org/example/springboot/service/ApplicationService.java`

在投递成功的方法中调用：

```java
@Resource
private HotPositionService hotPositionService;

// 在投递成功的位置添加
@Transactional(rollbackFor = Exception.class)
public Long applyPosition(ApplicationDTO dto) {
    // ... 原有投递逻辑 ...
    
    // 投递成功后，记录热度
    hotPositionService.recordApplication(dto.getPositionId());
    
    return application.getId();
}
```

---

#### 步骤5: 创建热门职位Controller

**文件**: `src/main/java/org/example/springboot/controller/HotPositionController.java`

```java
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
```

---

#### 步骤6: 启用定时任务

**文件**: `src/main/java/org/example/springboot/SpringbootApplication.java`

在主启动类上添加注解：

```java
@SpringBootApplication
@EnableScheduling  // 启用定时任务
public class SpringbootApplication {
    public static void main(String[] args) {
        SpringApplication.run(SpringbootApplication.class, args);
    }
}
```

---

### 1.3 前端实现

#### 页面1: 首页热门职位模块

**文件**: `frontend/src/views/Home.vue` 或新建组件 `HotPositionList.vue`

```vue
<template>
  <div class="hot-positions">
    <div class="section-header">
      <h2>🔥 热门职位</h2>
      <el-radio-group v-model="timeRange" size="small" @change="loadHotPositions">
        <el-radio-button label="daily">今日</el-radio-button>
        <el-radio-button label="weekly">本周</el-radio-button>
        <el-radio-button label="monthly">本月</el-radio-button>
      </el-radio-group>
    </div>

    <el-skeleton :loading="loading" animated>
      <template #template>
        <el-card v-for="i in 5" :key="i" class="skeleton-card">
          <el-skeleton-item variant="text" style="width: 60%" />
          <el-skeleton-item variant="text" style="width: 40%" />
        </el-card>
      </template>

      <template #default>
        <el-empty v-if="hotPositions.length === 0" description="暂无热门职位" />
        
        <div v-else class="position-list">
          <el-card 
            v-for="(item, index) in hotPositions" 
            :key="item.positionId"
            class="position-card"
            shadow="hover"
            @click="goToDetail(item.positionId)"
          >
            <div class="rank-badge" :class="'rank-' + (index + 1)">
              {{ index + 1 }}
            </div>
            
            <div class="position-info">
              <div class="position-header">
                <h3 class="position-name">
                  <el-tag v-if="item.isHot" type="danger" size="small" effect="dark">
                    🔥 热门
                  </el-tag>
                  {{ item.positionName }}
                </h3>
                <span class="hot-score">热度: {{ item.hotScore }}</span>
              </div>
              
              <div class="position-meta">
                <span class="company">{{ item.companyName }}</span>
                <span class="salary">{{ item.salaryMin }}k-{{ item.salaryMax }}k</span>
                <span class="location">{{ item.workAddress }}</span>
              </div>
              
              <div class="position-tags">
                <el-tag size="small">{{ item.positionType }}</el-tag>
              </div>
            </div>
          </el-card>
        </div>
      </template>
    </el-skeleton>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'

const router = useRouter()
const loading = ref(false)
const timeRange = ref('daily')
const hotPositions = ref([])

// 加载热门职位
const loadHotPositions = async () => {
  loading.value = true
  try {
    const data = await request.get('/position/hot/list', {
      params: {
        timeRange: timeRange.value,
        topN: 10
      }
    })
    hotPositions.value = data || []
  } catch (error) {
    console.error('加载热门职位失败', error)
    ElMessage.error('加载热门职位失败')
  } finally {
    loading.value = false
  }
}

// 跳转到职位详情
const goToDetail = (positionId) => {
  router.push(`/position/${positionId}`)
}

onMounted(() => {
  loadHotPositions()
})
</script>

<style scoped>
.hot-positions {
  margin: 20px 0;
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}

.section-header h2 {
  margin: 0;
  font-size: 20px;
  color: #333;
}

.position-list {
  display: grid;
  gap: 15px;
}

.position-card {
  cursor: pointer;
  transition: all 0.3s;
  position: relative;
  padding-left: 50px;
}

.position-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
}

.rank-badge {
  position: absolute;
  left: 15px;
  top: 50%;
  transform: translateY(-50%);
  width: 30px;
  height: 30px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: bold;
  color: white;
}

.rank-1 {
  background: linear-gradient(135deg, #ff6b6b, #ee5a6f);
}

.rank-2 {
  background: linear-gradient(135deg, #ffa726, #fb8c00);
}

.rank-3 {
  background: linear-gradient(135deg, #66bb6a, #43a047);
}

.rank-4, .rank-5 {
  background: #90a4ae;
}

.position-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}

.position-name {
  margin: 0;
  font-size: 16px;
  color: #333;
  display: flex;
  align-items: center;
  gap: 8px;
}

.hot-score {
  font-size: 12px;
  color: #ff6b6b;
  font-weight: bold;
}

.position-meta {
  display: flex;
  gap: 15px;
  margin-bottom: 10px;
  font-size: 14px;
  color: #666;
}

.company {
  color: #409eff;
}

.salary {
  color: #f56c6c;
  font-weight: bold;
}

.position-tags {
  display: flex;
  gap: 8px;
}

.skeleton-card {
  margin-bottom: 15px;
}
</style>
```

---

#### 页面2: 职位详情页显示热门标签

**文件**: `frontend/src/views/PositionDetail.vue`

在职位详情页面添加热门标识：

```vue
<template>
  <div class="position-detail">
    <!-- 职位头部 -->
    <el-card class="header-card">
      <div class="position-header">
        <h1>{{ position.positionName }}</h1>
        
        <!-- 热门标签 -->
        <el-tag 
          v-if="isHotPosition" 
          type="danger" 
          size="large" 
          effect="dark"
          class="hot-tag"
        >
          🔥 热门职位
        </el-tag>
        
        <div class="salary">{{ position.salaryMin }}k-{{ position.salaryMax }}k</div>
      </div>
      
      <div class="meta-info">
        <span>{{ position.companyName }}</span>
        <span>{{ position.workAddress }}</span>
        <span>热度: {{ hotScore }}</span>
      </div>
    </el-card>
    
    <!-- 其他内容... -->
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import request from '@/utils/request'

const route = useRoute()
const position = ref({})
const isHotPosition = ref(false)
const hotScore = ref(0)

// 加载职位详情
const loadPositionDetail = async () => {
  const positionId = route.params.id
  
  try {
    // 加载职位详情
    const data = await request.get(`/position/${positionId}`)
    position.value = data
    
    // 检查是否为热门职位
    const hotCheck = await request.get(`/position/hot/check/${positionId}`, {
      params: { timeRange: 'daily', threshold: 50 }
    })
    isHotPosition.value = hotCheck
    
    // 获取热度分数
    const score = await request.get(`/position/hot/score/${positionId}`, {
      params: { timeRange: 'daily' }
    })
    hotScore.value = score
    
  } catch (error) {
    console.error('加载职位详情失败', error)
  }
}

onMounted(() => {
  loadPositionDetail()
})
</script>

<style scoped>
.hot-tag {
  animation: pulse 2s infinite;
}

@keyframes pulse {
  0%, 100% {
    opacity: 1;
  }
  50% {
    opacity: 0.7;
  }
}
</style>
```

---

#### API封装

**文件**: `frontend/src/api/position.js`

```javascript
import request from '@/utils/request'

// 获取热门职位列表
export function getHotPositions(params) {
  return request.get('/position/hot/list', { params })
}

// 检查职位是否为热门
export function checkHotPosition(positionId, params) {
  return request.get(`/position/hot/check/${positionId}`, { params })
}

// 获取职位热度分数
export function getHotScore(positionId, params) {
  return request.get(`/position/hot/score/${positionId}`, { params })
}
```

---

### 1.4 数据库优化（可选）

如果需要持久化热门职位数据，可以创建统计表：

```sql
-- 职位热度统计表
CREATE TABLE `position_hot_stats` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `position_id` BIGINT NOT NULL COMMENT '职位ID',
    `stat_date` DATE NOT NULL COMMENT '统计日期',
    `view_count` INT DEFAULT 0 COMMENT '浏览次数',
    `apply_count` INT DEFAULT 0 COMMENT '投递次数',
    `hot_score` INT DEFAULT 0 COMMENT '热度分数',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_position_date` (`position_id`, `stat_date`),
    INDEX `idx_stat_date` (`stat_date`),
    INDEX `idx_hot_score` (`hot_score`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='职位热度统计表';
```

---

## 🔒 二、分布式锁实现

### 2.1 业务场景分析

#### 需要分布式锁的场景
1. **防止重复投递**：同一学生对同一职位只能投递一次
2. **防止简历重复上传**：同一用户同时上传多份简历
3. **防止面试邀请重复发送**：避免给用户发送多条相同面试通知
4. **防止库存超卖**：职位招聘人数限制（如果有限制）

#### 技术方案对比

| 方案 | 优点 | 缺点 | 推荐度 |
|------|------|------|--------|
| **Redis SETNX** | 简单高效，性能好 | 需要手动处理超时 | ⭐⭐⭐⭐⭐ |
| **Redisson** | 功能完善，自动续期 | 引入额外依赖 | ⭐⭐⭐⭐ |
| **数据库唯一索引** | 强一致性 | 性能较差 | ⭐⭐⭐ |

**最终选择**: Redis SETNX（简单高效，适合当前项目）

---

### 2.2 后端实现

#### 步骤1: 扩展RedisUtil添加分布式锁方法

**文件**: `src/main/java/org/example/springboot/util/RedisUtil.java`

添加以下方法：

```java
/**
 * 尝试获取分布式锁（SETNX）
 * 
 * @param lockKey 锁的key
 * @param requestId 请求标识（用于释放锁时验证）
 * @param expireTime 过期时间（秒）
 * @return 是否获取成功
 */
public Boolean tryLock(String lockKey, String requestId, long expireTime) {
    return redisTemplate.opsForValue().setIfAbsent(lockKey, requestId, expireTime, TimeUnit.SECONDS);
}

/**
 * 释放分布式锁（使用Lua脚本保证原子性）
 * 
 * @param lockKey 锁的key
 * @param requestId 请求标识
 * @return 是否释放成功
 */
public Boolean releaseLock(String lockKey, String requestId) {
    String luaScript = 
        "if redis.call('get', KEYS[1]) == ARGV[1] then " +
        "   return redis.call('del', KEYS[1]) " +
        "else " +
        "   return 0 " +
        "end";
    
    Long result = redisTemplate.execute(
        new org.springframework.data.redis.core.script.DefaultRedisScript<>(luaScript, Long.class),
        Collections.singletonList(lockKey),
        requestId
    );
    
    return result != null && result == 1;
}

/**
 * 执行带分布式锁的操作
 * 
 * @param lockKey 锁的key
 * @param expireTime 锁过期时间（秒）
 * @param action 要执行的操作
 * @param <T> 返回值类型
 * @return 操作结果
 */
public <T> T executeWithLock(String lockKey, long expireTime, java.util.function.Supplier<T> action) {
    String requestId = UUID.randomUUID().toString();
    Boolean locked = tryLock(lockKey, requestId, expireTime);
    
    if (!locked) {
        throw new RuntimeException("获取锁失败，请稍后重试");
    }
    
    try {
        return action.get();
    } finally {
        releaseLock(lockKey, requestId);
    }
}
```

需要在文件顶部添加导入：

```java
import java.util.UUID;
import java.util.Collections;
```

---

#### 步骤2: 创建分布式锁工具类（可选，更优雅的方式）

**文件**: `src/main/java/org/example/springboot/util/DistributedLock.java`

```java
package org.example.springboot.util;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.springboot.exception.ServiceException;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 分布式锁工具类
 */
@Slf4j
@Component
public class DistributedLock {

    @Resource
    private RedisUtil redisUtil;

    /**
     * 默认锁过期时间（秒）
     */
    private static final long DEFAULT_LOCK_EXPIRE = 10;

    /**
     * 默认等待时间（毫秒）
     */
    private static final long DEFAULT_WAIT_TIME = 3000;

    /**
     * 执行带锁的操作（使用默认配置）
     * 
     * @param lockKey 锁的key
     * @param action 要执行的操作
     * @return 操作结果
     */
    public <T> T execute(String lockKey, Supplier<T> action) {
        return execute(lockKey, DEFAULT_LOCK_EXPIRE, action);
    }

    /**
     * 执行带锁的操作
     * 
     * @param lockKey 锁的key
     * @param expireTime 锁过期时间（秒）
     * @param action 要执行的操作
     * @return 操作结果
     */
    public <T> T execute(String lockKey, long expireTime, Supplier<T> action) {
        String requestId = generateRequestId();
        
        // 尝试获取锁
        Boolean locked = redisUtil.tryLock(lockKey, requestId, expireTime);
        if (!locked) {
            log.warn("获取分布式锁失败, lockKey: {}", lockKey);
            throw new ServiceException("操作过于频繁，请稍后重试");
        }

        try {
            log.debug("获取分布式锁成功, lockKey: {}", lockKey);
            return action.get();
        } catch (Exception e) {
            log.error("执行锁定操作失败, lockKey: {}", lockKey, e);
            throw e;
        } finally {
            // 释放锁
            Boolean released = redisUtil.releaseLock(lockKey, requestId);
            if (released) {
                log.debug("释放分布式锁成功, lockKey: {}", lockKey);
            } else {
                log.warn("释放分布式锁失败, lockKey: {}", lockKey);
            }
        }
    }

    /**
     * 尝试执行带锁的操作（不抛异常）
     * 
     * @param lockKey 锁的key
     * @param waitTime 等待时间（毫秒）
     * @param expireTime 锁过期时间（秒）
     * @param action 要执行的操作
     * @return 操作结果，如果获取锁失败返回null
     */
    public <T> T tryExecute(String lockKey, long waitTime, long expireTime, Supplier<T> action) {
        String requestId = generateRequestId();
        long endTime = System.currentTimeMillis() + waitTime;

        while (System.currentTimeMillis() < endTime) {
            Boolean locked = redisUtil.tryLock(lockKey, requestId, expireTime);
            if (locked) {
                try {
                    return action.get();
                } finally {
                    redisUtil.releaseLock(lockKey, requestId);
                }
            }

            // 等待100ms后重试
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }

        log.warn("获取分布式锁超时, lockKey: {}", lockKey);
        return null;
    }

    /**
     * 生成请求ID
     */
    private String generateRequestId() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
```

---

#### 步骤3: 在ApplicationService中使用分布式锁

**文件**: `src/main/java/org/example/springboot/service/ApplicationService.java`

修改投递方法，防止重复投递：

```java
package org.example.springboot.service;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.springboot.DTO.ApplicationDTO;
import org.example.springboot.entity.Application;
import org.example.springboot.entity.Position;
import org.example.springboot.entity.Student;
import org.example.springboot.exception.ServiceException;
import org.example.springboot.mapper.ApplicationMapper;
import org.example.springboot.mapper.PositionMapper;
import org.example.springboot.mapper.StudentMapper;
import org.example.springboot.util.DistributedLock;
import org.example.springboot.util.JwtTokenUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Service
public class ApplicationService {

    @Resource
    private ApplicationMapper applicationMapper;

    @Resource
    private PositionMapper positionMapper;

    @Resource
    private StudentMapper studentMapper;

    @Resource
    private DistributedLock distributedLock;

    @Resource
    private HotPositionService hotPositionService;

    /**
     * 投递简历（使用分布式锁防止重复投递）
     */
    @Transactional(rollbackFor = Exception.class)
    public Long applyPosition(ApplicationDTO dto) {
        // 获取当前学生
        Student student = getCurrentStudent();
        Long positionId = dto.getPositionId();

        // 构建锁的key: application:lock:{studentId}:{positionId}
        String lockKey = String.format("application:lock:%d:%d", student.getId(), positionId);

        // 使用分布式锁执行投递操作
        return distributedLock.execute(lockKey, () -> {
            // 1. 检查是否已经投递过
            Application existingApplication = applicationMapper.checkDuplicateApplication(
                student.getId(), positionId
            );
            
            if (existingApplication != null) {
                throw new ServiceException("您已经投递过该职位，请勿重复投递");
            }

            // 2. 检查职位是否存在且状态正常
            Position position = positionMapper.selectById(positionId);
            if (position == null) {
                throw new ServiceException("职位不存在");
            }
            
            if (position.getStatus() != 1) {
                throw new ServiceException("该职位已下线或审核中，无法投递");
            }

            // 3. 创建投递记录
            Application application = new Application();
            application.setPositionId(positionId);
            application.setStudentId(student.getId());
            application.setResumeId(dto.getResumeId());
            application.setStatus(0); // 待处理
            application.setApplyTime(LocalDateTime.now());
            application.setCreateTime(LocalDateTime.now());

            applicationMapper.insert(application);

            // 4. 记录投递热度
            hotPositionService.recordApplication(positionId);

            log.info("投递成功, 学生ID: {}, 职位ID: {}, 申请ID: {}", 
                student.getId(), positionId, application.getId());

            return application.getId();
        });
    }

    private Student getCurrentStudent() {
        // 参考现有实现
        return null;
    }
}
```

---

#### 步骤4: 在ResumeService中使用分布式锁

**文件**: `src/main/java/org/example/springboot/service/ResumeService.java`

防止简历重复上传：

```java
@Resource
private DistributedLock distributedLock;

/**
 * 上传简历（使用分布式锁防止并发上传）
 */
@Transactional(rollbackFor = Exception.class)
public Long uploadResume(MultipartFile file, String resumeName, Boolean isDefault) {
    Student student = getCurrentStudent();
    
    // 构建锁的key: resume:upload:{studentId}
    String lockKey = String.format("resume:upload:%d", student.getId());

    return distributedLock.execute(lockKey, 5, () -> {
        // 检查简历数量限制
        int resumeCount = resumeMapper.countByStudentId(student.getId());
        if (resumeCount >= 5) {
            throw new ServiceException("最多只能上传5份简历");
        }

        // 保存文件
        String fileUrl = saveFile(file);

        // 创建简历记录
        Resume resume = new Resume();
        resume.setStudentId(student.getId());
        resume.setResumeName(resumeName);
        resume.setResumeFile(fileUrl);
        resume.setIsDefault(isDefault != null ? isDefault : false);
        resume.setCreateTime(LocalDateTime.now());

        resumeMapper.insert(resume);

        log.info("简历上传成功, 学生ID: {}, 简历ID: {}", student.getId(), resume.getId());

        return resume.getId();
    });
}
```

---

#### 步骤5: 在InterviewService中使用分布式锁

**文件**: `src/main/java/org/example/springboot/service/InterviewService.java`

防止重复发送面试邀请：

```java
@Resource
private DistributedLock distributedLock;

/**
 * 发送面试邀请（使用分布式锁防止重复发送）
 */
@Transactional(rollbackFor = Exception.class)
public Long sendInterviewInvitation(Interview interview) {
    String lockKey = String.format("interview:send:%d:%d", 
        interview.getApplicationId(), interview.getPositionId());

    return distributedLock.execute(lockKey, 10, () -> {
        // 检查是否已经发送过面试邀请
        Interview existing = interviewMapper.checkDuplicateInvitation(
            interview.getApplicationId()
        );
        
        if (existing != null) {
            throw new ServiceException("已发送过面试邀请，请勿重复发送");
        }

        // 设置面试时间
        interview.setInterviewTime(LocalDateTime.now());
        interview.setStatus(0); // 待确认
        interview.setCreateTime(LocalDateTime.now());

        interviewMapper.insert(interview);

        // TODO: 发送通知（邮件/短信）

        log.info("面试邀请发送成功, 申请ID: {}", interview.getApplicationId());

        return interview.getId();
    });
}
```

---

### 2.3 前端实现

#### 防重复提交指令

**文件**: `frontend/src/directives/preventRepeat.js`

```javascript
// 防止重复点击指令
export default {
  mounted(el, binding) {
    el.addEventListener('click', () => {
      if (!el.disabled) {
        el.disabled = true
        setTimeout(() => {
          el.disabled = false
        }, binding.value || 2000)
      }
    })
  }
}
```

**注册指令**:

**文件**: `frontend/src/main.js`

```javascript
import { createApp } from 'vue'
import preventRepeat from './directives/preventRepeat'

const app = createApp(App)
app.directive('prevent-repeat', preventRepeat)
app.mount('#app')
```

**使用示例**:

```vue
<template>
  <el-button 
    v-prevent-repeat="3000" 
    type="primary" 
    @click="submitApplication"
  >
    投递简历
  </el-button>
</template>
```

---

#### 全局Loading遮罩

**文件**: `frontend/src/utils/request.js`

在axios拦截器中添加全局Loading：

```javascript
import axios from 'axios'
import { ElLoading, ElMessage } from 'element-plus'
import router from '@/router'

let loadingInstance = null
let requestCount = 0

// 显示Loading
function showLoading() {
  if (requestCount === 0) {
    loadingInstance = ElLoading.service({
      lock: true,
      text: '加载中...',
      background: 'rgba(0, 0, 0, 0.7)'
    })
  }
  requestCount++
}

// 隐藏Loading
function hideLoading() {
  requestCount--
  if (requestCount <= 0) {
    requestCount = 0
    if (loadingInstance) {
      loadingInstance.close()
    }
  }
}

const service = axios.create({
  baseURL: '/api',
  timeout: 15000
})

// 请求拦截器
service.interceptors.request.use(
  config => {
    // POST/PUT/DELETE请求显示Loading
    if (['post', 'put', 'delete'].includes(config.method?.toLowerCase())) {
      showLoading()
    }
    
    const token = localStorage.getItem('token')
    if (token) {
      config.headers['Authorization'] = `Bearer ${token}`
    }
    return config
  },
  error => {
    hideLoading()
    return Promise.reject(error)
  }
)

// 响应拦截器
service.interceptors.response.use(
  response => {
    hideLoading()
    const { code, msg, data } = response.data
    
    if (code === '200') {
      return data
    } else {
      ElMessage.error(msg || '请求失败')
      return Promise.reject(new Error(msg))
    }
  },
  error => {
    hideLoading()
    
    if (error.response?.status === 401) {
      ElMessage.error('登录已过期，请重新登录')
      router.push('/login')
    } else if (error.message?.includes('稍后重试')) {
      // 分布式锁失败的友好提示
      ElMessage.warning('操作过于频繁，请稍后重试')
    } else {
      ElMessage.error(error.message || '网络错误')
    }
    
    return Promise.reject(error)
  }
)

export default service
```

---

## 📊 三、性能优化建议

### 3.1 热门职位优化

#### 1. 异步记录热度
使用Spring Event异步记录，不阻塞主流程：

```java
// 创建事件
public class PositionViewEvent extends ApplicationEvent {
    private final Long positionId;
    
    public PositionViewEvent(Object source, Long positionId) {
        super(source);
        this.positionId = positionId;
    }
    
    public Long getPositionId() {
        return positionId;
    }
}

// 发布事件
@Autowired
private ApplicationEventPublisher eventPublisher;

eventPublisher.publishEvent(new PositionViewEvent(this, positionId));

// 监听事件
@EventListener
@Async
public void handlePositionView(PositionViewEvent event) {
    hotPositionService.recordView(event.getPositionId());
}
```

#### 2. 批量更新
定时任务每小时将Redis热度同步到数据库：

```java
@Scheduled(cron = "0 0 * * * ?") // 每小时执行
public void syncHotStatsToDatabase() {
    log.info("开始同步热门职位统计数据到数据库");
    
    // 从Redis获取所有热门职位
    Set<Object> positionIds = redisUtil.zReverseRange(HOT_POSITION_DAILY, 0, -1);
    
    if (positionIds != null && !positionIds.isEmpty()) {
        for (Object positionIdObj : positionIds) {
            Long positionId = ((Number) positionIdObj).longValue();
            Double score = redisUtil.zScore(HOT_POSITION_DAILY, positionId);
            
            if (score != null) {
                // 保存到数据库
                saveToDatabase(positionId, score.intValue());
            }
        }
    }
    
    log.info("热门职位统计数据同步完成");
}
```

---

### 3.2 分布式锁优化

#### 1. 锁粒度优化
- **粗粒度锁**: `application:lock:{studentId}` - 锁定整个用户
- **细粒度锁**: `application:lock:{studentId}:{positionId}` - 锁定具体职位 ✅ 推荐

#### 2. 锁超时时间
- 短操作（查询）: 3-5秒
- 中等操作（插入）: 5-10秒
- 长操作（复杂业务）: 10-30秒

#### 3. 降级策略
如果Redis不可用，降级为数据库唯一索引：

```java
try {
    return distributedLock.execute(lockKey, action);
} catch (Exception e) {
    log.warn("Redis锁失败，降级为数据库锁", e);
    // 使用数据库事务 + 唯一索引
    return executeWithDatabaseLock(action);
}
```

---

## 🧪 四、测试方案

### 4.1 单元测试

**文件**: `src/test/java/org/example/springboot/service/HotPositionServiceTest.java`

```java
@SpringBootTest
class HotPositionServiceTest {

    @Autowired
    private HotPositionService hotPositionService;

    @Autowired
    private RedisUtil redisUtil;

    @Test
    void testRecordView() {
        Long positionId = 1L;
        
        // 记录3次浏览
        hotPositionService.recordView(positionId);
        hotPositionService.recordView(positionId);
        hotPositionService.recordView(positionId);
        
        // 验证热度分数
        int score = hotPositionService.getHotScore(positionId, "daily");
        assertEquals(3, score);
    }

    @Test
    void testRecordApplication() {
        Long positionId = 1L;
        
        // 记录2次投递
        hotPositionService.recordApplication(positionId);
        hotPositionService.recordApplication(positionId);
        
        // 验证热度分数（每次+5）
        int score = hotPositionService.getHotScore(positionId, "daily");
        assertEquals(10, score);
    }

    @Test
    void testGetHotPositions() {
        // 准备测试数据
        for (long i = 1; i <= 20; i++) {
            hotPositionService.recordView(i);
            if (i <= 5) {
                hotPositionService.recordApplication(i);
            }
        }
        
        // 获取TOP 10
        List<Map<String, Object>> hotPositions = hotPositionService.getHotPositions("daily", 10);
        
        assertEquals(10, hotPositions.size());
        assertTrue(hotPositions.get(0).get("hotScore") >= hotPositions.get(1).get("hotScore"));
    }
}
```

---

### 4.2 并发测试

**文件**: `src/test/java/org/example/springboot/service/ApplicationServiceConcurrencyTest.java`

```java
@SpringBootTest
class ApplicationServiceConcurrencyTest {

    @Autowired
    private ApplicationService applicationService;

    @Test
    void testConcurrentApplication() throws InterruptedException {
        Long positionId = 1L;
        int threadCount = 10;
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);

        // 模拟10个线程同时投递
        for (int i = 0; i < threadCount; i++) {
            new Thread(() -> {
                try {
                    ApplicationDTO dto = new ApplicationDTO();
                    dto.setPositionId(positionId);
                    dto.setResumeId(1L);
                    
                    applicationService.applyPosition(dto);
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    failCount.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            }).start();
        }

        latch.await();

        // 只有1个成功，其余失败
        assertEquals(1, successCount.get());
        assertEquals(threadCount - 1, failCount.get());
    }
}
```

---

## 📝 五、监控与告警

### 5.1 关键指标监控

```java
@Component
public class RedisMetrics {

    @Autowired
    private RedisUtil redisUtil;

    @Scheduled(fixedRate = 60000) // 每分钟上报
    public void reportMetrics() {
        // 热门职位数量
        Long dailyCount = redisUtil.zSize("position:hot:daily");
        Long weeklyCount = redisUtil.zSize("position:hot:weekly");
        Long monthlyCount = redisUtil.zSize("position:hot:monthly");
        
        log.info("热门职位统计 - 今日: {}, 本周: {}, 本月: {}", 
            dailyCount, weeklyCount, monthlyCount);
        
        // TODO: 上报到Prometheus
    }
}
```

---

### 5.2 异常告警

```java
@ExceptionHandler(ServiceException.class)
public Result<?> handleServiceException(ServiceException e) {
    if (e.getMessage().contains("稍后重试")) {
        // 记录告警日志
        log.warn("分布式锁竞争频繁: {}", e.getMessage());
        
        // TODO: 发送告警通知
    }
    
    return Result.error(e.getMessage());
}
```

---

## 📚 六、常见问题FAQ

### Q1: 热门职位数据丢失怎么办？
**A**: Redis是内存存储，重启会丢失。解决方案：
1. 开启Redis持久化（RDB/AOF）
2. 定时同步到MySQL（每小时）
3. 系统启动时从MySQL恢复最近的数据

### Q2: 分布式锁超时但业务还在执行怎么办？
**A**: 
1. 合理设置超时时间（比预计执行时间长2-3倍）
2. 使用Redisson的看门狗机制（自动续期）
3. 业务逻辑幂等性设计

### Q3: 如何防止缓存穿透？
**A**: 
1. 布隆过滤器预判
2. 缓存空值（短期过期）
3. 参数校验前置

### Q4: 热门职位分数怎么计算更合理？
**A**: 综合多维度因素：
```
热度分数 = 浏览次数×1 + 投递次数×5 + 收藏次数×3 + 分享次数×2
```
可根据业务调整权重。

---

## ✅ 七、验收标准

### 功能验收
- [ ] 职位浏览能正确记录热度
- [ ] 职位投递能正确记录热度（权重更高）
- [ ] 能获取今日/本周/本月热门职位TOP N
- [ ] 职位详情页显示热门标签和热度分数
- [ ] 定时任务能按时清空历史数据

### 性能验收
- [ ] 记录热度操作耗时 < 5ms（异步）
- [ ] 获取热门职位列表耗时 < 50ms
- [ ] 支持1000+ QPS的浏览记录

### 稳定性验收
- [ ] 分布式锁能防止重复投递
- [ ] 并发测试通过率100%
- [ ] Redis故障时有降级方案
- [ ] 锁超时后能正确释放

---

## 🎯 八、实施步骤总结

### 第1天: 后端基础开发
1. 扩展RedisUtil工具类
2. 创建HotPositionService
3. 创建DistributedLock工具类
4. 集成到PositionService和ApplicationService

### 第2天: 接口开发与测试
1. 创建HotPositionController
2. 编写单元测试
3. 进行并发测试
4. 修复Bug

### 第3天: 前端开发
1. 创建热门职位组件
2. 修改职位详情页
3. 添加防重复提交指令
4. 优化用户体验

### 第4天: 联调与优化
1. 前后端联调
2. 性能测试
3. 监控接入
4. 文档完善

---

**文档版本**: v1.0  
**创建时间**: 2026-04-17  
**适用项目**: 校园招聘系统  
**技术栈**: Spring Boot 3.2 + Redis + Vue 3
