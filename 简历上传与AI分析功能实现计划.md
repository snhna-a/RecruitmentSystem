# 简历上传与AI分析功能实现计划

## 📋 项目背景

### 现有系统情况
- **校园招聘系统**：Spring Boot 3.2 + MySQL + MyBatis-Plus + Java 17
- **已有功能**：简历管理（CRUD）、简历润色（AI优化）
- **已有表结构**：`resume` 表包含 `resumeFile` 字段存储文件路径

### AI面试系统特点
- **技术栈**：Spring Boot 4.0 + PostgreSQL + pgvector + Java 21 + Spring AI 2.0
- **核心能力**：
  - 多格式文档解析（PDF/DOCX/TXT）使用 Apache Tika
  - 异步简历分析（Redis Stream）
  - AI智能评分与建议
  - 向量数据库支持语义检索

---

## 🎯 需求分析

### 核心功能
1. **用户上传简历文件**（PDF/DOCX/DOC/TXT）
2. **AI自动分析简历内容**
3. **生成结构化分析报告**
4. **保存分析结果到数据库**
5. **前端展示分析报告**

### 关键约束
- ❌ **不改动AI面试系统代码**（独立部署）
- ❌ **不改变校园招聘系统数据库结构**（MySQL）
- ✅ **通过HTTP API调用AI服务**
- ✅ **复用现有resume表结构**

---

## 🔍 技术方案选型

### 方案对比

| 方案 | 优点 | 缺点 | 推荐度 |
|------|------|------|--------|
| **方案A：微服务调用** | 无需改DB、技术解耦、易维护 | 网络延迟、依赖外部服务 | ⭐⭐⭐⭐⭐ |
| **方案B：代码迁移整合** | 统一管理、无网络开销 | 需大量改造、版本冲突严重 | ⭐⭐ |
| **方案C：自建AI分析** | 完全自主可控 | 开发成本高、重复造轮子 | ⭐ |

### ✅ 最终选择：方案A（微服务调用）

**架构设计**：
```
┌─────────────────────┐         HTTP API         ┌──────────────────────┐
│  校园招聘系统        │ ◄─────────────────────► │  AI面试系统          │
│  (Spring Boot 3.2)  │                          │  (Spring Boot 4.0)   │
│                     │                          │                      │
│  - MySQL            │                          │  - PostgreSQL        │
│  - MyBatis-Plus     │                          │  - JPA               │
│  - Redis            │                          │  - Redis Stream      │
│  - 用户认证(JWT)    │                          │  - Apache Tika       │
│                     │                          │  - Spring AI 2.0     │
└─────────────────────┘                          └──────────────────────┘
         ↓                                                  ↓
    前端统一入口                                      独立部署(8080端口)
```

---

## 📊 数据库设计分析

### 现有resume表结构
```sql
CREATE TABLE resume (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    student_id BIGINT NOT NULL,           -- 学生ID
    resume_name VARCHAR(255),              -- 简历名称
    resume_content TEXT,                   -- 简历内容(JSON格式)
    resume_file VARCHAR(500),              -- 简历文件路径
    is_default BOOLEAN DEFAULT FALSE,      -- 是否默认简历
    create_time DATETIME,                  -- 创建时间
    update_time DATETIME                   -- 更新时间
);
```

### 需要扩展的字段（建议）

#### 方案1：新增字段（推荐⭐⭐⭐⭐）
```sql
ALTER TABLE resume ADD COLUMN ai_analysis_status VARCHAR(20) DEFAULT 'PENDING' 
    COMMENT 'AI分析状态: PENDING/PROCESSING/COMPLETED/FAILED';

ALTER TABLE resume ADD COLUMN ai_analysis_result TEXT 
    COMMENT 'AI分析结果(JSON格式)';

ALTER TABLE resume ADD COLUMN ai_analysis_time DATETIME 
    COMMENT 'AI分析完成时间';

ALTER TABLE resume ADD COLUMN ai_overall_score DECIMAL(5,2) 
    COMMENT 'AI综合评分(0-100)';

ALTER TABLE resume ADD COLUMN ai_suggestions TEXT 
    COMMENT 'AI改进建议';
```

**优点**：
- 数据结构清晰
- 查询效率高
- 便于统计分析

**缺点**：
- 需要执行DDL语句

---

#### 方案2：复用resume_content字段（⭐⭐⭐）
将AI分析结果合并到现有的`resume_content` JSON中：

```json
{
  "basicInfo": {...},
  "education": [...],
  "workExperience": [...],
  "projectExperience": [...],
  "skills": [...],
  "selfEvaluation": "...",
  
  "aiAnalysis": {
    "status": "COMPLETED",
    "analysisTime": "2026-04-17T10:30:00",
    "overallScore": 85.5,
    "strengths": ["技术栈匹配", "项目经验丰富"],
    "weaknesses": ["缺少量化成果", "自我评价过于笼统"],
    "suggestions": [
      "建议在项目经历中添加具体的数据指标",
      "自我评价应更突出个人特色"
    ],
    "skillMatch": {
      "java": {"level": "熟练", "matchScore": 90},
      "spring": {"level": "精通", "matchScore": 95}
    },
    "detailedReport": "完整的AI分析文本..."
  }
}
```

**优点**：
- 无需修改表结构
- 数据集中管理

**缺点**：
- JSON嵌套过深，查询不便
- 无法直接SQL统计

---

#### 方案3：新建关联表（⭐⭐⭐⭐⭐ 最规范）
```sql
CREATE TABLE resume_ai_analysis (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    resume_id BIGINT NOT NULL UNIQUE,              -- 关联简历ID
    analysis_status VARCHAR(20) DEFAULT 'PENDING', -- 分析状态
    overall_score DECIMAL(5,2),                    -- 综合评分
    strengths TEXT,                                -- 优势(JSON数组)
    weaknesses TEXT,                               -- 劣势(JSON数组)
    suggestions TEXT,                              -- 建议(JSON数组)
    skill_analysis TEXT,                           -- 技能分析(JSON)
    detailed_report TEXT,                          -- 详细报告
    analysis_time DATETIME,                        -- 分析完成时间
    error_message TEXT,                            -- 错误信息(失败时)
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    
    FOREIGN KEY (resume_id) REFERENCES resume(id) ON DELETE CASCADE,
    INDEX idx_status (analysis_status),
    INDEX idx_score (overall_score)
);
```

**优点**：
- 符合数据库范式
- 查询性能最优
- 便于扩展和维护
- 支持复杂统计分析

**缺点**：
- 需要创建新表
- 联表查询稍复杂

---

### ✅ 推荐方案：方案3（新建关联表）

**理由**：
1. **职责分离**：简历基本信息 vs AI分析结果
2. **性能优化**：避免大JSON字段影响查询
3. **扩展性强**：未来可添加更多分析维度
4. **统计方便**：可直接SQL聚合查询（平均分、分布等）

---

## 🔧 实现步骤详解

### 第一阶段：环境准备（1天）

#### 1.1 启动AI面试系统
```bash
cd D:\PfSoftWare\Project\interview-guide-master

# 配置环境变量
copy .env.example .env
# 编辑.env，填入AI_BAILIAN_API_KEY

# Docker一键启动
docker-compose up -d
```

**验证服务**：
```bash
# 检查容器状态
docker-compose ps

# 测试API连通性
curl http://localhost:8080/actuator/health
```

**预期输出**：
```json
{"status":"UP"}
```

---

#### 1.2 确认AI系统API接口

查看AI面试系统的Controller，确认以下接口：

| 接口 | 方法 | 路径 | 说明 |
|------|------|------|------|
| 上传简历 | POST | `/api/resumes/upload` | 上传文件并触发分析 |
| 查询分析状态 | GET | `/api/resumes/{id}/status` | 轮询分析进度 |
| 获取分析结果 | GET | `/api/resumes/{id}/analysis` | 获取完整分析报告 |

**注意**：如果AI系统没有现成的REST API，需要先在其项目中创建API接口。

---

### 第二阶段：数据库设计（0.5天）

#### 2.1 创建SQL脚本

**文件**：`src/main/resources/db/migration/V1__create_resume_ai_analysis.sql`

```sql
-- 创建简历AI分析表
CREATE TABLE IF NOT EXISTS resume_ai_analysis (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键ID',
    resume_id BIGINT NOT NULL UNIQUE COMMENT '关联简历ID',
    
    -- 分析状态
    analysis_status VARCHAR(20) NOT NULL DEFAULT 'PENDING' 
        COMMENT '分析状态: PENDING待分析/PROCESSING分析中/COMPLETED已完成/FAILED失败',
    
    -- 评分与结果
    overall_score DECIMAL(5,2) COMMENT '综合评分(0-100)',
    strengths JSON COMMENT '优势列表',
    weaknesses JSON COMMENT '劣势列表',
    suggestions JSON COMMENT '改进建议列表',
    skill_analysis JSON COMMENT '技能分析详情',
    detailed_report TEXT COMMENT '详细分析报告',
    
    -- 时间记录
    analysis_time DATETIME COMMENT '分析完成时间',
    error_message TEXT COMMENT '错误信息(失败时)',
    
    -- 审计字段
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    
    -- 外键约束
    FOREIGN KEY (resume_id) REFERENCES resume(id) ON DELETE CASCADE,
    
    -- 索引
    INDEX idx_status (analysis_status),
    INDEX idx_score (overall_score),
    INDEX idx_create_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='简历AI分析结果表';
```

---

#### 2.2 创建实体类

**文件**：`src/main/java/org/example/springboot/entity/ResumeAiAnalysis.java`

```java
package org.example.springboot.entity;

import com.baomidou.mybatisplus.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("resume_ai_analysis")
@Schema(description = "简历AI分析结果")
public class ResumeAiAnalysis {
    
    @TableId(type = IdType.AUTO)
    @Schema(description = "主键ID")
    private Long id;
    
    @Schema(description = "关联简历ID")
    private Long resumeId;
    
    @Schema(description = "分析状态: PENDING/PROCESSING/COMPLETED/FAILED")
    private String analysisStatus;
    
    @Schema(description = "综合评分(0-100)")
    private BigDecimal overallScore;
    
    @Schema(description = "优势列表(JSON)")
    private String strengths;
    
    @Schema(description = "劣势列表(JSON)")
    private String weaknesses;
    
    @Schema(description = "改进建议列表(JSON)")
    private String suggestions;
    
    @Schema(description = "技能分析详情(JSON)")
    private String skillAnalysis;
    
    @Schema(description = "详细分析报告")
    private String detailedReport;
    
    @Schema(description = "分析完成时间")
    private LocalDateTime analysisTime;
    
    @Schema(description = "错误信息")
    private String errorMessage;
    
    @TableField(fill = FieldFill.INSERT)
    @Schema(description = "创建时间")
    private LocalDateTime createTime;
    
    @TableField(fill = FieldFill.INSERT_UPDATE)
    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
}
```

---

#### 2.3 创建Mapper

**文件**：`src/main/java/org/example/springboot/mapper/ResumeAiAnalysisMapper.java`

```java
package org.example.springboot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.springboot.entity.ResumeAiAnalysis;

@Mapper
public interface ResumeAiAnalysisMapper extends BaseMapper<ResumeAiAnalysis> {
    // MyBatis-Plus提供基础CRUD，无需额外方法
}
```

---

### 第三阶段：后端开发（3-4天）

#### 3.1 创建DTO对象

##### 3.1.1 简历上传请求DTO

**文件**：`src/main/java/org/example/springboot/dto/ResumeUploadDTO.java`

```java
package org.example.springboot.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.springframework.web.multipart.MultipartFile;

@Data
@Schema(description = "简历上传请求")
public class ResumeUploadDTO {
    
    @Schema(description = "简历文件(PDF/DOCX/DOC/TXT)")
    private MultipartFile file;
    
    @Schema(description = "简历名称(可选,默认使用文件名)")
    private String resumeName;
    
    @Schema(description = "是否设置为默认简历")
    private Boolean isDefault = false;
}
```

##### 3.1.2 AI分析结果DTO

**文件**：`src/main/java/org/example/springboot/dto/AIAnalysisResultDTO.java`

```java
package org.example.springboot.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Schema(description = "AI分析结果")
public class AIAnalysisResultDTO {
    
    @Schema(description = "分析状态")
    private String status;
    
    @Schema(description = "综合评分")
    private BigDecimal overallScore;
    
    @Schema(description = "优势列表")
    private List<String> strengths;
    
    @Schema(description = "劣势列表")
    private List<String> weaknesses;
    
    @Schema(description = "改进建议")
    private List<String> suggestions;
    
    @Schema(description = "技能分析")
    private SkillAnalysisDTO skillAnalysis;
    
    @Schema(description = "详细报告")
    private String detailedReport;
    
    @Schema(description = "分析完成时间")
    private LocalDateTime analysisTime;
    
    @Data
    @Schema(description = "技能分析")
    public static class SkillAnalysisDTO {
        private String skillName;
        private String proficiency;
        private BigDecimal matchScore;
        private String comment;
    }
}
```

---

#### 3.2 创建AI服务客户端

**文件**：`src/main/java/org/example/springboot/client/AIInterviewServiceClient.java`

```java
package org.example.springboot.client;

import lombok.extern.slf4j.Slf4j;
import org.example.springboot.dto.AIAnalysisResultDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
public class AIInterviewServiceClient {

    @Value("${ai.interview.service.url:http://localhost:8080}")
    private String aiServiceUrl;

    private final RestTemplate restTemplate = new RestTemplate();

    /**
     * 上传简历到AI服务进行分析
     * 
     * @param file 简历文件
     * @param userId 用户ID
     * @return 分析任务ID
     */
    public String uploadResumeForAnalysis(MultipartFile file, Long userId) {
        try {
            String url = aiServiceUrl + "/api/resumes/upload";
            
            // 构建multipart请求
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.MULTIPART_FORM_DATA);
            
            MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
            body.add("file", new ByteArrayResource(file.getBytes()) {
                @Override
                public String getFilename() {
                    return file.getOriginalFilename();
                }
            });
            body.add("userId", userId);
            
            HttpEntity<MultiValueMap<String, Object>> requestEntity = 
                new HttpEntity<>(body, headers);
            
            // 发送请求
            ResponseEntity<Map> response = restTemplate.postForEntity(
                url, requestEntity, Map.class);
            
            if (response.getStatusCode() == HttpStatus.OK && response.getBody() != null) {
                Map<String, Object> result = response.getBody();
                String resumeId = (String) result.get("resumeId");
                log.info("简历上传成功, AI任务ID: {}", resumeId);
                return resumeId;
            } else {
                throw new RuntimeException("AI服务返回异常状态: " + response.getStatusCode());
            }
            
        } catch (Exception e) {
            log.error("调用AI简历分析服务失败", e);
            throw new RuntimeException("AI服务调用失败: " + e.getMessage(), e);
        }
    }

    /**
     * 查询AI分析状态
     * 
     * @param aiResumeId AI系统中的简历ID
     * @return 分析状态
     */
    public String checkAnalysisStatus(String aiResumeId) {
        try {
            String url = aiServiceUrl + "/api/resumes/" + aiResumeId + "/status";
            
            ResponseEntity<Map> response = restTemplate.getForEntity(url, Map.class);
            
            if (response.getStatusCode() == HttpStatus.OK && response.getBody() != null) {
                Map<String, Object> result = response.getBody();
                return (String) result.get("status");
            }
            
            return "UNKNOWN";
            
        } catch (Exception e) {
            log.error("查询AI分析状态失败, aiResumeId: {}", aiResumeId, e);
            return "ERROR";
        }
    }

    /**
     * 获取AI分析结果
     * 
     * @param aiResumeId AI系统中的简历ID
     * @return 分析结果
     */
    public AIAnalysisResultDTO getAnalysisResult(String aiResumeId) {
        try {
            String url = aiServiceUrl + "/api/resumes/" + aiResumeId + "/analysis";
            
            ResponseEntity<Map> response = restTemplate.getForEntity(url, Map.class);
            
            if (response.getStatusCode() == HttpStatus.OK && response.getBody() != null) {
                Map<String, Object> result = response.getBody();
                
                // 转换为DTO
                AIAnalysisResultDTO dto = new AIAnalysisResultDTO();
                dto.setStatus((String) result.get("status"));
                dto.setOverallScore(new BigDecimal(result.get("overallScore").toString()));
                dto.setDetailedReport((String) result.get("detailedReport"));
                // ... 其他字段映射
                
                return dto;
            }
            
            return null;
            
        } catch (Exception e) {
            log.error("获取AI分析结果失败, aiResumeId: {}", aiResumeId, e);
            throw new RuntimeException("获取分析结果失败: " + e.getMessage(), e);
        }
    }
}
```

---

#### 3.3 配置文件上传

**文件**：`src/main/java/org/example/springboot/service/FileStorageService.java`

```java
package org.example.springboot.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

@Slf4j
@Service
public class FileStorageService {

    @Value("${file.upload.path:./files}")
    private String uploadPath;

    @Value("${file.upload.url-prefix:/api/files}")
    private String urlPrefix;

    /**
     * 保存简历文件
     * 
     * @param file 上传的文件
     * @return 文件访问URL
     */
    public String saveResumeFile(MultipartFile file) {
        try {
            // 验证文件类型
            String originalFilename = file.getOriginalFilename();
            if (originalFilename == null || !isValidResumeFile(originalFilename)) {
                throw new IllegalArgumentException("不支持的文件格式，仅支持PDF/DOCX/DOC/TXT");
            }

            // 验证文件大小（限制10MB）
            if (file.getSize() > 10 * 1024 * 1024) {
                throw new IllegalArgumentException("文件大小不能超过10MB");
            }

            // 生成唯一文件名
            String extension = getFileExtension(originalFilename);
            String fileName = UUID.randomUUID().toString() + "." + extension;
            
            // 按日期分目录存储
            String dateDir = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
            String dirPath = uploadPath + "/resume/" + dateDir;
            
            // 创建目录
            File dir = new File(dirPath);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            
            // 保存文件
            Path filePath = Paths.get(dirPath, fileName);
            Files.write(filePath, file.getBytes());
            
            // 返回访问URL
            String fileUrl = urlPrefix + "/resume/" + dateDir + "/" + fileName;
            log.info("简历文件保存成功: {}", fileUrl);
            
            return fileUrl;
            
        } catch (IOException e) {
            log.error("文件保存失败", e);
            throw new RuntimeException("文件上传失败: " + e.getMessage(), e);
        }
    }

    /**
     * 验证是否为有效的简历文件格式
     */
    private boolean isValidResumeFile(String filename) {
        String lowerCase = filename.toLowerCase();
        return lowerCase.endsWith(".pdf") 
            || lowerCase.endsWith(".docx") 
            || lowerCase.endsWith(".doc") 
            || lowerCase.endsWith(".txt");
    }

    /**
     * 获取文件扩展名
     */
    private String getFileExtension(String filename) {
        int lastDotIndex = filename.lastIndexOf(".");
        if (lastDotIndex > 0) {
            return filename.substring(lastDotIndex + 1);
        }
        return "";
    }
}
```

---

#### 3.4 创建AI分析服务

**文件**：`src/main/java/org/example/springboot/service/ResumeAiAnalysisService.java`

```java
package org.example.springboot.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.example.springboot.client.AIInterviewServiceClient;
import org.example.springboot.dto.AIAnalysisResultDTO;
import org.example.springboot.entity.Resume;
import org.example.springboot.entity.ResumeAiAnalysis;
import org.example.springboot.exception.ServiceException;
import org.example.springboot.mapper.ResumeAiAnalysisMapper;
import org.example.springboot.mapper.ResumeMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class ResumeAiAnalysisService {

    @Autowired
    private ResumeMapper resumeMapper;
    
    @Autowired
    private ResumeAiAnalysisMapper analysisMapper;
    
    @Autowired
    private FileStorageService fileStorageService;
    
    @Autowired
    private AIInterviewServiceClient aiClient;
    
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 上传简历并触发AI分析
     * 
     * @param file 简历文件
     * @param studentId 学生ID
     * @param resumeName 简历名称
     * @param isDefault 是否设为默认
     * @return 简历ID
     */
    @Transactional
    public Long uploadAndAnalyze(MultipartFile file, Long studentId, 
                                  String resumeName, Boolean isDefault) {
        
        // 1. 保存文件到本地
        String fileUrl = fileStorageService.saveResumeFile(file);
        
        // 2. 创建简历记录
        Resume resume = new Resume();
        resume.setStudentId(studentId);
        resume.setResumeName(resumeName != null ? resumeName : file.getOriginalFilename());
        resume.setResumeFile(fileUrl);
        resume.setIsDefault(isDefault != null ? isDefault : false);
        resume.setCreateTime(LocalDateTime.now());
        
        resumeMapper.insert(resume);
        Long resumeId = resume.getId();
        log.info("简历记录创建成功, ID: {}", resumeId);
        
        // 3. 创建AI分析记录（初始状态PENDING）
        ResumeAiAnalysis analysis = new ResumeAiAnalysis();
        analysis.setResumeId(resumeId);
        analysis.setAnalysisStatus("PENDING");
        analysis.setCreateTime(LocalDateTime.now());
        
        analysisMapper.insert(analysis);
        log.info("AI分析记录创建成功, 简历ID: {}", resumeId);
        
        // 4. 异步调用AI服务进行分析
        triggerAiAnalysisAsync(resumeId, file);
        
        return resumeId;
    }

    /**
     * 异步触发AI分析
     */
    @Async
    public void triggerAiAnalysisAsync(Long resumeId, MultipartFile file) {
        try {
            log.info("开始异步AI分析, 简历ID: {}", resumeId);
            
            // 更新状态为PROCESSING
            updateAnalysisStatus(resumeId, "PROCESSING", null);
            
            // 调用AI服务上传简历
            String aiResumeId = aiClient.uploadResumeForAnalysis(file, resumeId);
            
            // 轮询等待分析完成（最多等待5分钟）
            AIAnalysisResultDTO result = waitForAnalysisCompletion(aiResumeId, 300);
            
            if (result != null && "COMPLETED".equals(result.getStatus())) {
                // 保存分析结果
                saveAnalysisResult(resumeId, result);
                log.info("AI分析完成, 简历ID: {}, 评分: {}", resumeId, result.getOverallScore());
            } else {
                // 分析失败或超时
                updateAnalysisStatus(resumeId, "FAILED", "AI分析超时或失败");
                log.warn("AI分析未完成, 简历ID: {}, 状态: {}", resumeId, 
                    result != null ? result.getStatus() : "TIMEOUT");
            }
            
        } catch (Exception e) {
            log.error("AI分析过程异常, 简历ID: {}", resumeId, e);
            updateAnalysisStatus(resumeId, "FAILED", e.getMessage());
        }
    }

    /**
     * 轮询等待AI分析完成
     * 
     * @param aiResumeId AI系统中的简历ID
     * @param maxWaitSeconds 最大等待时间（秒）
     * @return 分析结果
     */
    private AIAnalysisResultDTO waitForAnalysisCompletion(String aiResumeId, int maxWaitSeconds) {
        int elapsed = 0;
        int interval = 5; // 每5秒查询一次
        
        while (elapsed < maxWaitSeconds) {
            try {
                // 查询状态
                String status = aiClient.checkAnalysisStatus(aiResumeId);
                
                if ("COMPLETED".equals(status)) {
                    // 分析完成，获取结果
                    return aiClient.getAnalysisResult(aiResumeId);
                } else if ("FAILED".equals(status)) {
                    log.warn("AI分析失败, aiResumeId: {}", aiResumeId);
                    return null;
                }
                
                // 继续等待
                TimeUnit.SECONDS.sleep(interval);
                elapsed += interval;
                
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.error("等待AI分析被中断", e);
                return null;
            } catch (Exception e) {
                log.error("查询AI分析状态异常", e);
                elapsed += interval;
            }
        }
        
        log.warn("AI分析超时, aiResumeId: {}, 等待时间: {}秒", aiResumeId, maxWaitSeconds);
        return null;
    }

    /**
     * 保存AI分析结果
     */
    @Transactional
    public void saveAnalysisResult(Long resumeId, AIAnalysisResultDTO result) {
        try {
            // 查询分析记录
            LambdaQueryWrapper<ResumeAiAnalysis> query = new LambdaQueryWrapper<>();
            query.eq(ResumeAiAnalysis::getResumeId, resumeId);
            ResumeAiAnalysis analysis = analysisMapper.selectOne(query);
            
            if (analysis == null) {
                log.error("未找到分析记录, 简历ID: {}", resumeId);
                return;
            }
            
            // 更新分析结果
            analysis.setAnalysisStatus("COMPLETED");
            analysis.setOverallScore(result.getOverallScore());
            analysis.setStrengths(objectMapper.writeValueAsString(result.getStrengths()));
            analysis.setWeaknesses(objectMapper.writeValueAsString(result.getWeaknesses()));
            analysis.setSuggestions(objectMapper.writeValueAsString(result.getSuggestions()));
            analysis.setSkillAnalysis(objectMapper.writeValueAsString(result.getSkillAnalysis()));
            analysis.setDetailedReport(result.getDetailedReport());
            analysis.setAnalysisTime(LocalDateTime.now());
            analysis.setUpdateTime(LocalDateTime.now());
            
            analysisMapper.updateById(analysis);
            
            log.info("AI分析结果保存成功, 简历ID: {}", resumeId);
            
        } catch (Exception e) {
            log.error("保存AI分析结果失败, 简历ID: {}", resumeId, e);
            throw new RuntimeException("保存分析结果失败", e);
        }
    }

    /**
     * 更新分析状态
     */
    @Transactional
    public void updateAnalysisStatus(Long resumeId, String status, String errorMessage) {
        LambdaQueryWrapper<ResumeAiAnalysis> query = new LambdaQueryWrapper<>();
        query.eq(ResumeAiAnalysis::getResumeId, resumeId);
        ResumeAiAnalysis analysis = analysisMapper.selectOne(query);
        
        if (analysis != null) {
            analysis.setAnalysisStatus(status);
            analysis.setErrorMessage(errorMessage);
            analysis.setUpdateTime(LocalDateTime.now());
            analysisMapper.updateById(analysis);
        }
    }

    /**
     * 获取简历的AI分析结果
     * 
     * @param resumeId 简历ID
     * @return 分析结果
     */
    public ResumeAiAnalysis getAnalysisByResumeId(Long resumeId) {
        LambdaQueryWrapper<ResumeAiAnalysis> query = new LambdaQueryWrapper<>();
        query.eq(ResumeAiAnalysis::getResumeId, resumeId);
        return analysisMapper.selectOne(query);
    }

    /**
     * 重新触发AI分析
     * 
     * @param resumeId 简历ID
     */
    @Transactional
    public void reAnalyze(Long resumeId) {
        // 验证简历存在
        Resume resume = resumeMapper.selectById(resumeId);
        if (resume == null) {
            throw new ServiceException("简历不存在");
        }
        
        // 重置分析状态
        updateAnalysisStatus(resumeId, "PENDING", null);
        
        // 重新触发分析（需要重新读取文件）
        // TODO: 从resumeFile下载文件并重新上传到AI服务
        log.info("重新触发AI分析, 简历ID: {}", resumeId);
    }
}
```

---

#### 3.5 创建Controller

**文件**：`src/main/java/org/example/springboot/controller/ResumeAiController.java`

```java
package org.example.springboot.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.example.springboot.common.Result;
import org.example.springboot.entity.ResumeAiAnalysis;
import org.example.springboot.entity.Student;
import org.example.springboot.service.ResumeAiAnalysisService;
import org.example.springboot.util.JwtTokenUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Tag(name = "简历AI分析")
@RestController
@RequestMapping("/resume/ai")
public class ResumeAiController {

    @Autowired
    private ResumeAiAnalysisService aiAnalysisService;

    /**
     * 上传简历并进行AI分析
     */
    @Operation(summary = "上传简历并AI分析")
    @PostMapping("/upload")
    public Result<Long> uploadAndAnalyze(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "resumeName", required = false) String resumeName,
            @RequestParam(value = "isDefault", defaultValue = "false") Boolean isDefault) {
        
        try {
            // 获取当前学生ID
            Student student = getCurrentStudent();
            
            // 上传并触发分析
            Long resumeId = aiAnalysisService.uploadAndAnalyze(
                file, student.getId(), resumeName, isDefault);
            
            return Result.success(resumeId, "简历上传成功，AI分析进行中...");
            
        } catch (Exception e) {
            log.error("简历上传失败", e);
            return Result.error("上传失败: " + e.getMessage());
        }
    }

    /**
     * 查询AI分析结果
     */
    @Operation(summary = "查询AI分析结果")
    @GetMapping("/analysis/{resumeId}")
    public Result<ResumeAiAnalysis> getAnalysisResult(@PathVariable Long resumeId) {
        try {
            ResumeAiAnalysis analysis = aiAnalysisService.getAnalysisByResumeId(resumeId);
            
            if (analysis == null) {
                return Result.error("未找到分析结果");
            }
            
            return Result.success(analysis);
            
        } catch (Exception e) {
            log.error("查询分析结果失败", e);
            return Result.error("查询失败: " + e.getMessage());
        }
    }

    /**
     * 重新分析
     */
    @Operation(summary = "重新进行AI分析")
    @PostMapping("/reanalyze/{resumeId}")
    public Result<?> reAnalyze(@PathVariable Long resumeId) {
        try {
            aiAnalysisService.reAnalyze(resumeId);
            return Result.success("已重新触发AI分析");
            
        } catch (Exception e) {
            log.error("重新分析失败", e);
            return Result.error("重新分析失败: " + e.getMessage());
        }
    }

    /**
     * 获取当前登录学生
     */
    private Student getCurrentStudent() {
        // TODO: 实现获取当前学生的逻辑
        // 参考ResumeService中的getCurrentStudent()方法
        return null;
    }
}
```

---

#### 3.6 配置异步支持

**文件**：`src/main/java/org/example/springboot/config/AsyncConfig.java`

```java
package org.example.springboot.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean(name = "taskExecutor")
    public Executor taskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        
        // 核心线程数
        executor.setCorePoolSize(5);
        
        // 最大线程数
        executor.setMaxPoolSize(10);
        
        // 队列容量
        executor.setQueueCapacity(100);
        
        // 线程名前缀
        executor.setThreadNamePrefix("ai-analysis-");
        
        // 拒绝策略：由调用线程处理
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        
        // 等待所有任务结束后再关闭线程池
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        
        executor.initialize();
        return executor;
    }
}
```

---

#### 3.7 配置文件

**文件**：`src/main/resources/application.yml`

在现有配置基础上添加：

```yaml
# AI面试服务配置
ai:
  interview:
    service:
      url: http://localhost:8080  # AI服务地址

# 文件上传配置（已存在则跳过）
file:
  upload:
    path: ./files
    url-prefix: /api/files
    max-size: 10MB  # 最大文件大小

# Spring MVC配置
spring:
  servlet:
    multipart:
      max-file-size: 10MB
      max-request-size: 10MB
```

---

### 第四阶段：前端开发（2-3天）

#### 4.1 页面设计

##### 4.1.1 简历上传页面

**功能点**：
1. 拖拽上传区域
2. 文件格式提示（PDF/DOCX/DOC/TXT）
3. 文件大小限制（10MB）
4. 上传进度条
5. 上传成功后跳转到分析结果页

**UI组件**：
```jsx
// 伪代码示例
<Upload
  accept=".pdf,.docx,.doc,.txt"
  maxSize={10 * 1024 * 1024}
  onUpload={(file) => handleUpload(file)}
>
  <div className="upload-area">
    <Icon name="cloud-upload" />
    <p>拖拽简历文件到此处，或点击上传</p>
    <p className="hint">支持 PDF、DOCX、DOC、TXT 格式，最大 10MB</p>
  </div>
</Upload>
```

---

##### 4.1.2 分析结果展示页面

**布局设计**：
```
┌─────────────────────────────────────────────┐
│  简历AI分析报告                              │
├─────────────────────────────────────────────┤
│  📊 综合评分: 85.5/100                      │
│  ████████████████████░░░░                   │
├─────────────────────────────────────────────┤
│  ✅ 优势                                     │
│  • 技术栈与岗位匹配度高                      │
│  • 项目经验丰富                              │
│  • 有开源贡献                                │
├─────────────────────────────────────────────┤
│  ⚠️ 待改进                                   │
│  • 缺少量化成果                              │
│  • 自我评价过于笼统                          │
├─────────────────────────────────────────────┤
│  💡 改进建议                                 │
│  1. 在项目经历中添加具体数据指标             │
│  2. 突出个人技术特色                         │
│  3. 补充证书和奖项                           │
├─────────────────────────────────────────────┤
│  🛠️ 技能分析                                 │
│  ┌──────────┬────────┬──────┐               │
│  │ 技能     │ 熟练度 │ 匹配 │               │
│  ├──────────┼────────┼──────┤               │
│  │ Java     │ 精通   │ 95%  │               │
│  │ Spring   │ 熟练   │ 90%  │               │
│  │ MySQL    │ 熟悉   │ 85%  │               │
│  └──────────┴────────┴──────┘               │
├─────────────────────────────────────────────┤
│  📝 详细报告                                 │
│  [展开/收起]                                 │
│  ...详细的AI分析文本...                      │
└─────────────────────────────────────────────┘
```

---

#### 4.2 API调用封装

**文件**：`frontend/src/api/resume.js`

```javascript
import request from '@/utils/request'

/**
 * 上传简历并触发AI分析
 */
export function uploadResumeForAI(formData) {
  return request({
    url: '/resume/ai/upload',
    method: 'post',
    data: formData,
    headers: {
      'Content-Type': 'multipart/form-data'
    }
  })
}

/**
 * 查询AI分析结果
 */
export function getAIAnalysisResult(resumeId) {
  return request({
    url: `/resume/ai/analysis/${resumeId}`,
    method: 'get'
  })
}

/**
 * 重新分析
 */
export function reAnalyzeResume(resumeId) {
  return request({
    url: `/resume/ai/reanalyze/${resumeId}`,
    method: 'post'
  })
}
```

---

#### 4.3 状态轮询机制

由于AI分析是异步的，前端需要轮询查询分析状态：

```javascript
// 伪代码
const pollAnalysisStatus = async (resumeId) => {
  const maxAttempts = 60  // 最多轮询60次（5分钟）
  let attempts = 0
  
  const timer = setInterval(async () => {
    attempts++
    
    const result = await getAIAnalysisResult(resumeId)
    
    if (result.status === 'COMPLETED') {
      clearInterval(timer)
      // 显示完整分析报告
      showAnalysisReport(result)
      
    } else if (result.status === 'FAILED') {
      clearInterval(timer)
      showError('AI分析失败: ' + result.errorMessage)
      
    } else if (attempts >= maxAttempts) {
      clearInterval(timer)
      showError('AI分析超时，请稍后查看')
    }
    
  }, 5000)  // 每5秒查询一次
}
```

---

### 第五阶段：测试与优化（1-2天）

#### 5.1 单元测试

**测试用例**：
1. ✅ 文件上传验证（格式、大小）
2. ✅ AI服务调用成功场景
3. ✅ AI服务调用失败场景（超时、异常）
4. ✅ 分析结果保存正确性
5. ✅ 状态轮询逻辑

---

#### 5.2 集成测试

**测试流程**：
```
1. 上传PDF简历 → 验证文件保存成功
2. 检查AI分析记录创建 → 状态为PENDING
3. 等待异步分析完成 → 状态变为COMPLETED
4. 查询分析结果 → 验证数据完整性
5. 前端展示 → 验证UI渲染正确
```

---

#### 5.3 性能优化

**优化点**：
1. **文件上传**：使用分片上传（大文件）
2. **AI调用**：增加重试机制（最多3次）
3. **轮询优化**：使用WebSocket替代HTTP轮询（可选）
4. **缓存**：分析结果缓存到Redis（1小时）

---

## ⚠️ 风险与应对

### 风险1：AI服务不可用

**应对措施**：
- 添加熔断机制（Hystrix/Resilience4j）
- 降级策略：提示用户"AI分析暂时不可用，请稍后重试"
- 监控告警：AI服务宕机时发送通知

---

### 风险2：AI分析超时

**应对措施**：
- 设置合理超时时间（5分钟）
- 异步处理，不阻塞用户操作
- 提供"稍后查看"功能

---

### 风险3：文件格式兼容性问题

**应对措施**：
- 前端严格校验文件格式
- 后端二次验证
- 提供清晰的错误提示

---

### 风险4：并发上传导致服务器压力

**应对措施**：
- 限制单个用户同时上传数量（最多3个）
- 文件去重（MD5校验）
- 限流保护（每秒最多10个上传请求）

---

## 📅 实施时间表

| 阶段 | 任务 | 工期 | 负责人 |
|------|------|------|--------|
| **第1天** | 环境准备 + 数据库设计 | 1天 | 后端开发 |
| **第2-4天** | 后端开发（Service/Controller） | 3天 | 后端开发 |
| **第5-6天** | 前端开发（上传+展示页面） | 2天 | 前端开发 |
| **第7天** | 联调测试 + Bug修复 | 1天 | 全团队 |
| **第8天** | 性能优化 + 文档编写 | 1天 | 全团队 |

**总计**：8个工作日

---

## ✅ 验收标准

### 功能验收
- [ ] 用户可以上传PDF/DOCX/DOC/TXT格式简历
- [ ] 文件大小限制10MB
- [ ] 上传后自动触发AI分析
- [ ] 前端实时显示分析进度
- [ ] 分析完成后展示完整报告
- [ ] 支持重新分析功能

### 性能验收
- [ ] 文件上传响应时间 < 2秒
- [ ] AI分析平均耗时 < 3分钟
- [ ] 支持并发上传（QPS >= 10）

### 稳定性验收
- [ ] AI服务异常时有降级提示
- [ ] 分析失败后可重新触发
- [ ] 无内存泄漏
- [ ] 日志记录完整

---

## 📝 后续扩展规划

### 短期（1-2周）
1. **模拟面试功能**：基于分析结果生成面试题
2. **简历对比**：多份简历横向对比
3. **导出报告**：PDF格式的完整分析报告

### 中期（1-2月）
1. **岗位匹配度**：根据目标职位计算匹配分数
2. **智能推荐**：推荐适合的职位
3. **历史记录**：分析历史趋势图表

### 长期（3-6月）
1. **知识库增强**：结合行业知识库提升分析质量
2. **多模型融合**：集成多个AI模型提高准确性
3. **个性化训练**：根据薄弱环节推荐学习资源

---

## 🔗 相关文档

- [AI面试系统API文档](http://localhost:8080/swagger-ui.html)
- [校园招聘系统API文档](http://localhost:1235/doc.html)
- [数据库设计文档](./db/schema.sql)
- [部署指南](./deploy/README.md)

---

**文档版本**: v1.0  
**创建时间**: 2026-04-17  
**最后更新**: 2026-04-17  
**作者**: 校园招聘系统开发团队
