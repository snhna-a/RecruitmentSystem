# AI面试功能单体整合实现计划

## 📋 项目背景与目标

### 现状分析

#### 校园招聘系统（目标项目）
- **技术栈**: Spring Boot 3.2 + MySQL + MyBatis-Plus + Java 17 + Spring AI 1.0-SNAPSHOT
- **构建工具**: Maven
- **已有功能**: 简历管理、AI简历润色、职位投递等
- **数据库**: MySQL 8.0

#### AI面试系统（源项目）
- **技术栈**: Spring Boot 4.0 + PostgreSQL + JPA + Java 21 + Spring AI 2.0-M1
- **构建工具**: Gradle
- **核心功能**: 
  - Apache Tika文档解析（PDF/DOCX/TXT）
  - Redis Stream异步处理
  - pgvector向量存储
  - AI简历分析与评分
  - 模拟面试
- **数据库**: PostgreSQL 14+ with pgvector扩展

---

## ⚠️ 技术差异与挑战

### 1. 版本冲突矩阵

| 组件 | 校园招聘系统 | AI面试系统 | 兼容性 | 解决方案 |
|------|-------------|-----------|--------|---------|
| **Java** | 17 | 21 | ❌ 不兼容 | 降级到Java 17 |
| **Spring Boot** | 3.2.0 | 4.0.1 | ❌ 不兼容 | 保持3.2.0，适配API |
| **Spring AI** | 1.0.0-SNAPSHOT | 2.0.0-M1 | ❌ API变更大 | 使用1.0 API重写 |
| **ORM框架** | MyBatis-Plus | JPA/Hibernate | ⚠️ 需改造 | 改为MyBatis-Plus |
| **数据库** | MySQL 8.0 | PostgreSQL+pgvector | ❌ 向量库不同 | MySQL方案替代 |
| **构建工具** | Maven | Gradle | ⚠️ 需转换 | 转为Maven依赖 |
| **对象存储** | 本地文件系统 | RustFS/S3 | ⚠️ 可选 | 统一用本地存储 |
| **Redis客户端** | Spring Data Redis | Redisson 4.0 | ⚠️ API不同 | 统一用Spring Data Redis |

---

### 2. 核心技术难点

#### 难点1: Spring AI 2.0 → 1.0 API适配
```
Spring AI 2.0特性:
- ChatClient新API
- VectorStore抽象层
- BeanOutputConverter结构化输出

Spring AI 1.0对应:
- Prompt/ChatModel传统API
- 需要自定义向量存储
- 手动JSON解析
```

#### 难点2: PostgreSQL pgvector → MySQL替代方案
```
pgvector功能:
- 向量相似度搜索（COSINE_DISTANCE）
- HNSW索引
- 嵌入向量存储（1024维度）

MySQL替代方案:
- 方案A: 不使用向量检索，改用关键词匹配
- 方案B: 集成Milvus/Faiss外部向量库
- 方案C: 简化为基于规则的分析（推荐⭐⭐⭐⭐）
```

#### 难点3: Java 21特性降级
```
Java 21特性:
- Virtual Threads（虚拟线程）
- Record Pattern
- Switch Pattern Matching

Java 17兼容:
- 使用传统线程池
- 改为普通类
- 传统switch语句
```

#### 难点4: JPA → MyBatis-Plus改造
```
JPA特性:
- @Entity注解
- Repository接口
- EntityManager

MyBatis-Plus对应:
- @TableName注解
- BaseMapper接口
- LambdaQueryWrapper
```

---

## 🎯 整合策略选择

### 方案对比

| 方案 | 工作量 | 风险 | 维护成本 | 推荐度 |
|------|--------|------|---------|--------|
| **A. 完整代码迁移** | 极高（20-30天） | 高（版本冲突多） | 高（技术债） | ⭐⭐ |
| **B. 核心功能提取** | 中等（10-15天） | 中（需重写部分） | 中 | ⭐⭐⭐⭐ |
| **C. 微服务调用** | 低（5-8天） | 低（解耦清晰） | 低 | ⭐⭐⭐⭐⭐ |

---

### ✅ 最终选择：方案B（核心功能提取）

**理由**：
1. **避免微服务复杂度**：用户明确要求不使用微服务
2. **可控的工作量**：只提取简历分析核心逻辑
3. **技术栈统一**：全部适配到现有项目技术栈
4. **便于维护**：单一代码库，无网络调用开销

**不选择的理由**：
- 方案A：工作量太大，版本冲突难以解决
- 方案C：用户明确要求"不使用微服务"

---

## 📐 架构设计

### 整合后架构图

```
┌──────────────────────────────────────────────────────┐
│           校园招聘系统（单体应用）                      │
│         Spring Boot 3.2 + Java 17                    │
├──────────────────────────────────────────────────────┤
│                                                       │
│  ┌─────────────┐    ┌──────────────────────┐        │
│  │  Controller │───▶│   ResumeService      │        │
│  │  Layer      │    │   (已有)             │        │
│  └─────────────┘    └──────────────────────┘        │
│                        │                              │
│                        ▼                              │
│               ┌──────────────────┐                   │
│               │ AIAnalysisService│ ◀── 新增         │
│               │ (简历分析服务)    │                   │
│               └──────────────────┘                   │
│                        │                              │
│              ┌─────────┴─────────┐                   │
│              ▼                   ▼                   │
│     ┌────────────────┐  ┌────────────────┐          │
│     │ DocumentParser │  │ Spring AI      │          │
│     │ (Tika解析)     │  │ (Qwen API)     │          │
│     └────────────────┘  └────────────────┘          │
│              │                   │                   │
│              └─────────┬─────────┘                   │
│                        ▼                              │
│               ┌──────────────────┐                   │
│               │  MySQL Database  │                   │
│               │                  │                   │
│               │ - resume表       │                   │
│               │ - resume_ai_     │                   │
│               │   analysis表     │                   │
│               └──────────────────┘                   │
│                                                       │
└──────────────────────────────────────────────────────┘
```

---

## 🔧 详细实现方案

### 第一阶段：环境准备与依赖整合（2天）

#### 1.1 Java版本确认

**当前状态**: 
- 校园招聘系统: Java 17 ✅
- AI面试系统: Java 21 ❌

**操作**: 
- 保持Java 17不变
- 所有Java 21特性代码需要降级改写

---

#### 1.2 Maven依赖添加

**文件**: `pom.xml`

需要添加的依赖：

```xml
<!-- Apache Tika - 文档解析 -->
<dependency>
    <groupId>org.apache.tika</groupId>
    <artifactId>tika-core</artifactId>
    <version>2.9.2</version>
</dependency>
<dependency>
    <groupId>org.apache.tika</groupId>
    <artifactId>tika-parsers-standard-package</artifactId>
    <version>2.9.2</version>
</dependency>

<!-- Pinyin4j - 汉字转拼音（可选） -->
<dependency>
    <groupId>com.belerweb</groupId>
    <artifactId>pinyin4j</artifactId>
    <version>2.5.0</version>
</dependency>

<!-- iText 8 - PDF导出（如果已有iText 5，需升级或共存） -->
<!-- 注意：项目已有iText 5.5.13.3，建议保留，新增功能用iText 8 -->
<dependency>
    <groupId>com.itextpdf</groupId>
    <artifactId>itext-core</artifactId>
    <version>8.0.5</version>
    <type>pom</type>
</dependency>
<dependency>
    <groupId>com.itextpdf</groupId>
    <artifactId>font-asian</artifactId>
    <version>8.0.5</version>
</dependency>

<!-- MapStruct - 对象映射（可选，也可手动映射） -->
<dependency>
    <groupId>org.mapstruct</groupId>
    <artifactId>mapstruct</artifactId>
    <version>1.6.3</version>
</dependency>
<dependency>
    <groupId>org.mapstruct</groupId>
    <artifactId>mapstruct-processor</artifactId>
    <version>1.6.3</version>
    <scope>provided</scope>
</dependency>

<!-- AWS S3 SDK（如果使用对象存储，否则可省略） -->
<dependency>
    <groupId>software.amazon.awssdk</groupId>
    <artifactId>s3</artifactId>
    <version>2.29.51</version>
</dependency>
```

**注意事项**:
1. **iText版本冲突**: 项目已有iText 5.x，新增iText 8.x可能冲突
   - 方案A: 升级所有iText相关代码到8.x（工作量大）
   - 方案B: 新功能用iText 8，旧功能保留iText 5（包名不同，可共存）✅ 推荐

2. **Spring AI版本**: 保持现有的1.0.0-SNAPSHOT，不使用2.0

---

#### 1.3 配置文件整合

**文件**: `application.yml`

在现有配置基础上添加：

```yaml
# ==================== AI简历分析配置 ====================
app:
  # AI配置
  ai:
    # 使用现有的OpenAI配置（已配置阿里云DashScope）
    # spring.ai.openai 已存在，无需重复配置
    
    # 结构化输出重试配置
    structured-max-attempts: 2
    structured-include-last-error: true
  
  # 简历上传配置
  resume:
    upload-dir: ${java.io.tmpdir}/campus-recruitment/resumes
    allowed-types:
      - application/pdf
      - application/msword
      - application/vnd.openxmlformats-officedocument.wordprocessingml.document
      - text/plain
    max-file-size: 10MB  # 简历限制10MB
  
  # AI分析配置
  analysis:
    # 异步处理线程池
    thread-pool:
      core-size: 5
      max-size: 10
      queue-capacity: 100
    # 分析超时时间（秒）
    timeout: 300
    # 轮询间隔（秒）
    poll-interval: 5

# 文件上传大小限制（Spring Boot）
spring:
  servlet:
    multipart:
      max-file-size: 10MB
      max-request-size: 10MB
```

---

### 第二阶段：数据库设计与迁移（1天）

#### 2.1 数据库选型决策

**问题**: AI面试系统使用PostgreSQL + pgvector，但校园招聘系统使用MySQL

**解决方案对比**:

| 方案 | 优点 | 缺点 | 推荐度 |
|------|------|------|--------|
| **A. 引入PostgreSQL** | 完整保留向量功能 | 双数据库运维复杂 | ⭐⭐ |
| **B. MySQL + UDF向量** | 单数据库 | MySQL向量支持弱 | ⭐⭐⭐ |
| **C. 简化为规则分析** | 无需向量库，实现简单 | 失去语义检索能力 | ⭐⭐⭐⭐⭐ |
| **D. 外部向量库(Milvus)** | 专业向量检索 | 增加组件复杂度 | ⭐⭐⭐ |

**✅ 最终选择：方案C（简化为规则分析）**

**理由**:
1. **首期目标仅是简历分析**，不需要复杂的向量检索
2. **降低技术复杂度**：避免引入新数据库
3. **快速上线**：2周内可完成
4. **后续可扩展**：未来需要时再引入向量库

---

#### 2.2 创建数据表

**SQL脚本**: `src/main/resources/db/migration/V1__create_resume_ai_analysis.sql`

```sql
-- ============================================
-- 简历AI分析结果表
-- ============================================
CREATE TABLE IF NOT EXISTS `resume_ai_analysis` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `resume_id` BIGINT NOT NULL UNIQUE COMMENT '关联简历ID',
    
    -- 分析状态
    `analysis_status` VARCHAR(20) NOT NULL DEFAULT 'PENDING' 
        COMMENT '分析状态: PENDING待分析/PROCESSING分析中/COMPLETED已完成/FAILED失败',
    
    -- 评分与结果
    `overall_score` DECIMAL(5,2) COMMENT '综合评分(0-100)',
    `strengths` JSON COMMENT '优势列表',
    `weaknesses` JSON COMMENT '劣势列表',
    `suggestions` JSON COMMENT '改进建议列表',
    `skill_analysis` JSON COMMENT '技能分析详情',
    `detailed_report` TEXT COMMENT '详细分析报告',
    
    -- 原始简历文本（用于重新分析）
    `extracted_text` LONGTEXT COMMENT '从简历文件中提取的纯文本',
    
    -- 时间记录
    `analysis_time` DATETIME COMMENT '分析完成时间',
    `error_message` TEXT COMMENT '错误信息(失败时)',
    
    -- 审计字段
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    
    -- 外键约束
    FOREIGN KEY (`resume_id`) REFERENCES `resume`(`id`) ON DELETE CASCADE,
    
    -- 索引
    INDEX `idx_status` (`analysis_status`),
    INDEX `idx_score` (`overall_score`),
    INDEX `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='简历AI分析结果表';
```

**说明**:
- 使用MySQL 8.0的JSON类型存储结构化数据
- `extracted_text`字段保存解析后的纯文本，方便重新分析
- 外键级联删除：删除简历时自动删除分析结果

---

#### 2.3 创建实体类

**文件**: `src/main/java/org/example/springboot/entity/ResumeAiAnalysis.java`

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
    
    @Schema(description = "优势列表(JSON数组)")
    private String strengths;
    
    @Schema(description = "劣势列表(JSON数组)")
    private String weaknesses;
    
    @Schema(description = "改进建议列表(JSON数组)")
    private String suggestions;
    
    @Schema(description = "技能分析详情(JSON)")
    private String skillAnalysis;
    
    @Schema(description = "详细分析报告")
    private String detailedReport;
    
    @Schema(description = "提取的简历纯文本")
    private String extractedText;
    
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

#### 2.4 创建Mapper

**文件**: `src/main/java/org/example/springboot/mapper/ResumeAiAnalysisMapper.java`

```java
package org.example.springboot.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.springboot.entity.ResumeAiAnalysis;

@Mapper
public interface ResumeAiAnalysisMapper extends BaseMapper<ResumeAiAnalysis> {
    // MyBatis-Plus提供基础CRUD
}
```

---

### 第三阶段：核心功能开发（5-7天）

#### 3.1 文档解析服务（Apache Tika）

**文件**: `src/main/java/org/example/springboot/service/DocumentParserService.java`

```java
package org.example.springboot.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

@Slf4j
@Service
public class DocumentParserService {

    private final Tika tika = new Tika();
    private final AutoDetectParser parser = new AutoDetectParser();

    /**
     * 从简历文件中提取文本
     * 
     * @param file 上传的文件
     * @return 提取的纯文本
     */
    public String extractText(MultipartFile file) {
        try (InputStream inputStream = file.getInputStream()) {
            
            // 验证文件类型
            String mimeType = tika.detect(inputStream);
            if (!isValidMimeType(mimeType)) {
                throw new IllegalArgumentException("不支持的文件格式: " + mimeType);
            }
            
            // 重置流
            inputStream.reset();
            
            // 使用Tika解析文档
            BodyContentHandler handler = new BodyContentHandler(10 * 1024 * 1024); // 10MB限制
            Metadata metadata = new Metadata();
            ParseContext context = new ParseContext();
            
            parser.parse(inputStream, handler, metadata, context);
            
            String text = handler.toString();
            
            // 清理空白字符
            text = cleanText(text);
            
            log.info("文档解析成功, 文件名: {}, 提取文本长度: {}", 
                file.getOriginalFilename(), text.length());
            
            return text;
            
        } catch (IOException | TikaException e) {
            log.error("文档解析失败", e);
            throw new RuntimeException("文档解析失败: " + e.getMessage(), e);
        }
    }

    /**
     * 验证MIME类型
     */
    private boolean isValidMimeType(String mimeType) {
        return "application/pdf".equals(mimeType)
            || "application/msword".equals(mimeType)
            || "application/vnd.openxmlformats-officedocument.wordprocessingml.document".equals(mimeType)
            || "text/plain".equals(mimeType);
    }

    /**
     * 清理文本
     */
    private String cleanText(String text) {
        if (text == null) {
            return "";
        }
        
        // 移除多余空白
        text = text.replaceAll("\\s+", " ");
        
        // 移除控制字符
        text = text.replaceAll("[\\x00-\\x1F\\x7F]", "");
        
        return text.trim();
    }
}
```

**说明**:
- 使用Apache Tika自动检测并解析多种文档格式
- 限制文本大小为10MB，防止内存溢出
- 清理无用字符，提高AI分析质量

---

#### 3.2 AI分析服务

**文件**: `src/main/java/org/example/springboot/service/ResumeAiAnalysisService.java`

```java
package org.example.springboot.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.example.springboot.entity.Resume;
import org.example.springboot.entity.ResumeAiAnalysis;
import org.example.springboot.exception.ServiceException;
import org.example.springboot.mapper.ResumeAiAnalysisMapper;
import org.example.springboot.mapper.ResumeMapper;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class ResumeAiAnalysisService {

    @Autowired
    private ResumeMapper resumeMapper;
    
    @Autowired
    private ResumeAiAnalysisMapper analysisMapper;
    
    @Autowired
    private DocumentParserService documentParser;
    
    @Autowired
    @Qualifier("open-ai")  // 使用现有的ChatClient配置
    private ChatModel chatModel;
    
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 上传简历并触发AI分析
     */
    @Transactional
    public Long uploadAndAnalyze(MultipartFile file, Long studentId, 
                                  String resumeName, Boolean isDefault) {
        
        // 1. 验证文件
        validateFile(file);
        
        // 2. 保存文件到本地
        String fileUrl = saveResumeFile(file);
        
        // 3. 创建简历记录
        Resume resume = createResumeRecord(studentId, resumeName, fileUrl, isDefault);
        Long resumeId = resume.getId();
        
        // 4. 创建AI分析记录（初始状态PENDING）
        createAnalysisRecord(resumeId);
        
        // 5. 异步触发AI分析
        triggerAiAnalysisAsync(resumeId, file);
        
        return resumeId;
    }

    /**
     * 异步执行AI分析
     */
    @Async("taskExecutor")
    public void triggerAiAnalysisAsync(Long resumeId, MultipartFile file) {
        try {
            log.info("开始AI分析, 简历ID: {}", resumeId);
            
            // 更新状态为PROCESSING
            updateAnalysisStatus(resumeId, "PROCESSING", null);
            
            // 1. 解析文档提取文本
            String extractedText = documentParser.extractText(file);
            
            if (extractedText.isEmpty() || extractedText.length() < 100) {
                throw new ServiceException("简历内容过少，无法分析");
            }
            
            // 保存提取的文本
            saveExtractedText(resumeId, extractedText);
            
            // 2. 调用AI进行分析
            Map<String, Object> analysisResult = performAiAnalysis(extractedText);
            
            // 3. 保存分析结果
            saveAnalysisResult(resumeId, analysisResult);
            
            log.info("AI分析完成, 简历ID: {}, 评分: {}", 
                resumeId, analysisResult.get("overallScore"));
            
        } catch (Exception e) {
            log.error("AI分析失败, 简历ID: {}", resumeId, e);
            updateAnalysisStatus(resumeId, "FAILED", e.getMessage());
        }
    }

    /**
     * 执行AI分析
     */
    private Map<String, Object> performAiAnalysis(String resumeText) {
        try {
            // 构建提示词
            String prompt = buildAnalysisPrompt(resumeText);
            
            // 调用AI模型
            SystemMessage systemMessage = new SystemMessage(prompt);
            UserMessage userMessage = new UserMessage("请分析这份简历");
            
            Prompt aiPrompt = new Prompt(java.util.List.of(systemMessage, userMessage));
            String response = chatModel.call(aiPrompt).getResult().getOutput().getContent();
            
            // 解析AI响应
            return parseAnalysisResponse(response);
            
        } catch (Exception e) {
            log.error("AI调用失败", e);
            throw new RuntimeException("AI分析失败: " + e.getMessage(), e);
        }
    }

    /**
     * 构建分析提示词
     */
    private String buildAnalysisPrompt(String resumeText) {
        return """
            你是一位资深的HR专家和职业规划师，请对以下简历进行全面分析和评分。
            
            【简历内容】
            %s
            
            【分析要求】
            请从以下几个维度进行分析：
            
            1. **综合评分**（0-100分）
               - 教育背景（20%）
               - 工作经历（30%）
               - 项目经验（25%）
               - 技能匹配（15%）
               - 简历质量（10%）
            
            2. **优势分析**（列出3-5条）
               - 突出候选人的核心竞争力
               - 与市场需求匹配的亮点
            
            3. **劣势分析**（列出3-5条）
               - 指出简历中的不足之处
               - 可能影响求职的因素
            
            4. **改进建议**（列出5-8条具体建议）
               - 如何优化简历内容
               - 如何提升竞争力
            
            5. **技能分析**
               - 识别关键技术栈
               - 评估熟练程度
               - 与市场需求的匹配度
            
            【输出格式】
            请以JSON格式输出，结构如下：
            {
              "overallScore": 85.5,
              "strengths": ["优势1", "优势2", ...],
              "weaknesses": ["劣势1", "劣势2", ...],
              "suggestions": ["建议1", "建议2", ...],
              "skillAnalysis": [
                {
                  "skillName": "Java",
                  "proficiency": "精通",
                  "matchScore": 90,
                  "comment": "注释说明"
                }
              ],
              "detailedReport": "详细的分析报告文本..."
            }
            
            注意：
            1. 评分要客观公正，不要过高或过低
            2. 建议要具体可操作，不要泛泛而谈
            3. 必须输出合法的JSON格式
            """.formatted(resumeText);
    }

    /**
     * 解析AI响应
     */
    private Map<String, Object> parseAnalysisResponse(String response) {
        try {
            // 尝试提取JSON（AI可能在JSON前后添加说明文字）
            String jsonStr = extractJsonFromResponse(response);
            
            // 解析JSON
            Map<String, Object> result = objectMapper.readValue(
                jsonStr, 
                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {}
            );
            
            // 验证必要字段
            validateAnalysisResult(result);
            
            return result;
            
        } catch (Exception e) {
            log.error("解析AI响应失败", e);
            throw new RuntimeException("AI响应解析失败: " + e.getMessage(), e);
        }
    }

    /**
     * 从响应中提取JSON
     */
    private String extractJsonFromResponse(String response) {
        // 查找第一个{和最后一个}
        int start = response.indexOf('{');
        int end = response.lastIndexOf('}');
        
        if (start >= 0 && end > start) {
            return response.substring(start, end + 1);
        }
        
        // 如果没有找到，返回原始响应
        return response;
    }

    /**
     * 验证分析结果
     */
    private void validateAnalysisResult(Map<String, Object> result) {
        if (!result.containsKey("overallScore")) {
            throw new ServiceException("AI响应缺少overallScore字段");
        }
        
        if (!result.containsKey("strengths")) {
            throw new ServiceException("AI响应缺少strengths字段");
        }
        
        if (!result.containsKey("weaknesses")) {
            throw new ServiceException("AI响应缺少weaknesses字段");
        }
        
        if (!result.containsKey("suggestions")) {
            throw new ServiceException("AI响应缺少suggestions字段");
        }
    }

    // ==================== 辅助方法 ====================

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ServiceException("文件不能为空");
        }
        
        String filename = file.getOriginalFilename();
        if (filename == null || !isValidResumeFile(filename)) {
            throw new ServiceException("不支持的文件格式，仅支持PDF/DOCX/DOC/TXT");
        }
        
        if (file.getSize() > 10 * 1024 * 1024) {
            throw new ServiceException("文件大小不能超过10MB");
        }
    }

    private boolean isValidResumeFile(String filename) {
        String lower = filename.toLowerCase();
        return lower.endsWith(".pdf") 
            || lower.endsWith(".docx") 
            || lower.endsWith(".doc") 
            || lower.endsWith(".txt");
    }

    private String saveResumeFile(MultipartFile file) {
        // TODO: 调用现有的FileStorageService
        return "/api/files/resume/" + file.getOriginalFilename();
    }

    private Resume createResumeRecord(Long studentId, String resumeName, 
                                       String fileUrl, Boolean isDefault) {
        Resume resume = new Resume();
        resume.setStudentId(studentId);
        resume.setResumeName(resumeName != null ? resumeName : "AI分析简历");
        resume.setResumeFile(fileUrl);
        resume.setIsDefault(isDefault != null ? isDefault : false);
        resume.setCreateTime(LocalDateTime.now());
        
        resumeMapper.insert(resume);
        return resume;
    }

    private void createAnalysisRecord(Long resumeId) {
        ResumeAiAnalysis analysis = new ResumeAiAnalysis();
        analysis.setResumeId(resumeId);
        analysis.setAnalysisStatus("PENDING");
        analysis.setCreateTime(LocalDateTime.now());
        
        analysisMapper.insert(analysis);
    }

    private void saveExtractedText(Long resumeId, String text) {
        LambdaQueryWrapper<ResumeAiAnalysis> query = new LambdaQueryWrapper<>();
        query.eq(ResumeAiAnalysis::getResumeId, resumeId);
        ResumeAiAnalysis analysis = analysisMapper.selectOne(query);
        
        if (analysis != null) {
            analysis.setExtractedText(text);
            analysisMapper.updateById(analysis);
        }
    }

    @Transactional
    public void saveAnalysisResult(Long resumeId, Map<String, Object> result) {
        LambdaQueryWrapper<ResumeAiAnalysis> query = new LambdaQueryWrapper<>();
        query.eq(ResumeAiAnalysis::getResumeId, resumeId);
        ResumeAiAnalysis analysis = analysisMapper.selectOne(query);
        
        if (analysis == null) {
            throw new ServiceException("未找到分析记录");
        }
        
        try {
            analysis.setAnalysisStatus("COMPLETED");
            analysis.setOverallScore(new BigDecimal(result.get("overallScore").toString()));
            analysis.setStrengths(objectMapper.writeValueAsString(result.get("strengths")));
            analysis.setWeaknesses(objectMapper.writeValueAsString(result.get("weaknesses")));
            analysis.setSuggestions(objectMapper.writeValueAsString(result.get("suggestions")));
            analysis.setSkillAnalysis(objectMapper.writeValueAsString(result.get("skillAnalysis")));
            analysis.setDetailedReport((String) result.get("detailedReport"));
            analysis.setAnalysisTime(LocalDateTime.now());
            analysis.setUpdateTime(LocalDateTime.now());
            
            analysisMapper.updateById(analysis);
            
        } catch (Exception e) {
            log.error("保存分析结果失败", e);
            throw new RuntimeException("保存分析结果失败", e);
        }
    }

    private void updateAnalysisStatus(Long resumeId, String status, String errorMessage) {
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
     * 查询分析结果
     */
    public ResumeAiAnalysis getAnalysisByResumeId(Long resumeId) {
        LambdaQueryWrapper<ResumeAiAnalysis> query = new LambdaQueryWrapper<>();
        query.eq(ResumeAiAnalysis::getResumeId, resumeId);
        return analysisMapper.selectOne(query);
    }

    /**
     * 重新分析
     */
    @Transactional
    public void reAnalyze(Long resumeId) {
        Resume resume = resumeMapper.selectById(resumeId);
        if (resume == null) {
            throw new ServiceException("简历不存在");
        }
        
        // TODO: 从resumeFile重新读取文件并触发分析
        updateAnalysisStatus(resumeId, "PENDING", null);
        log.info("重新触发AI分析, 简历ID: {}", resumeId);
    }
}
```

---

#### 3.3 Controller接口

**文件**: `src/main/java/org/example/springboot/controller/ResumeAiController.java`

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
            Student student = getCurrentStudent();
            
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

    private Student getCurrentStudent() {
        // TODO: 参考ResumeService的实现
        return null;
    }
}
```

---

#### 3.4 异步配置

**文件**: `src/main/java/org/example/springboot/config/AsyncConfig.java`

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
        executor.setCorePoolSize(5);
        executor.setMaxPoolSize(10);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("ai-analysis-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }
}
```

---

### 第四阶段：前端开发（2-3天）

（参考微服务方案的前端实现，基本相同）

---

### 第五阶段：测试与优化（1-2天）

---

## ⚠️ 关键风险与应对

### 风险1: Spring AI 1.0 API限制

**问题**: Spring AI 1.0不支持BeanOutputConverter等高级特性

**应对**:
- 手动解析JSON响应
- 增加重试机制（最多2次）
- 提供友好的错误提示

---

### 风险2: AI响应格式不稳定

**问题**: AI可能输出非标准JSON

**应对**:
- 正则表达式提取JSON
- 容错解析
- 失败时返回原始文本

---

### 风险3: 大文件解析内存溢出

**问题**: Tika解析大PDF可能OOM

**应对**:
- 限制文件大小10MB
- 设置Tika解析器内存限制
- 异步处理，避免阻塞

---

### 风险4: MySQL JSON性能

**问题**: JSON字段查询效率低

**应对**:
- 仅在必要时查询JSON
- 考虑将关键字段单独建列
- 添加适当索引

---

## 📅 实施时间表

| 阶段 | 任务 | 工期 |
|------|------|------|
| **第1-2天** | 环境准备 + 依赖整合 | 2天 |
| **第3天** | 数据库设计与创建 | 1天 |
| **第4-8天** | 后端核心开发 | 5天 |
| **第9-10天** | 前端开发 | 2天 |
| **第11-12天** | 测试与优化 | 2天 |

**总计**: 12个工作日

---

## ✅ 验收标准

（同微服务方案）

---

## 🔗 与微服务方案对比

| 维度 | 微服务方案 | 单体整合方案 |
|------|-----------|------------|
| **开发工作量** | 5-8天 | 12天 |
| **技术复杂度** | 低 | 中高 |
| **版本冲突** | 无 | 需处理 |
| **运维复杂度** | 中（2个服务） | 低（1个服务） |
| **性能** | 中（网络开销） | 高（本地调用） |
| **可扩展性** | 高 | 中 |
| **推荐场景** | 团队大、长期维护 | 小团队、快速上线 |

---

**文档版本**: v1.0  
**创建时间**: 2026-04-17  
**作者**: 校园招聘系统开发团队
