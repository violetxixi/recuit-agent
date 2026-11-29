package com.recruit.resume.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 候选人简历实体，对应表 resume。
 * <p>
 * 保存上传文件元信息 + 规则解析后的结构化字段。原始文件落盘，数据库只存相对路径；
 * 解析结果允许用户人工修正（PUT 接口），修正后 raw_text 不改，仅覆盖结构化字段。
 */
@TableName("resume")
public class Resume {

    /** 解析状态：待解析 */
    public static final String STATUS_PENDING = "PENDING";
    /** 解析状态：解析中 */
    public static final String STATUS_PARSING = "PARSING";
    /** 解析状态：解析成功 */
    public static final String STATUS_SUCCESS = "SUCCESS";
    /** 解析状态：解析失败（可人工录入修正） */
    public static final String STATUS_FAILED = "FAILED";

    /** 来源：用户手动上传 */
    public static final String SOURCE_UPLOAD = "UPLOAD";
    /** 来源：邮件附件自动入库 */
    public static final String SOURCE_MAIL = "MAIL";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 上传人 id（数据隔离维度） */
    private Long userId;

    /** 来源邮件 id（mail_message.id）；手动上传为空 */
    private Long sourceMailId;

    /** 原始文件名 */
    private String fileName;

    /** 落盘相对路径 */
    private String filePath;

    /** 扩展名：pdf/doc/docx/jpg/jpeg/png */
    private String fileType;

    /** 文件大小（字节） */
    private Long fileSize;

    /** 解析状态：PENDING / PARSING / SUCCESS / FAILED */
    private String parseStatus;

    /** 解析失败原因 */
    private String parseError;

    /** 抽取/识别出的简历全文 */
    private String rawText;

    /** 姓名 */
    private String name;

    /** 手机号 */
    private String phone;

    /** 邮箱 */
    private String email;

    /** 工作年限（年），保留一位小数 */
    private BigDecimal workYears;

    /** 最高学历 */
    private String education;

    /** 毕业院校 */
    private String school;

    /** 专业 */
    private String major;

    /** 工作经历原文 */
    private String workExperience;

    /** 技能标签（逗号分隔） */
    private String skills;

    /** 简历来源：UPLOAD=手动上传，MAIL=邮件附件入库（V17 新增） */
    private String source;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getSourceMailId() { return sourceMailId; }
    public void setSourceMailId(Long sourceMailId) { this.sourceMailId = sourceMailId; }

    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }

    public String getFilePath() { return filePath; }
    public void setFilePath(String filePath) { this.filePath = filePath; }

    public String getFileType() { return fileType; }
    public void setFileType(String fileType) { this.fileType = fileType; }

    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }

    public String getParseStatus() { return parseStatus; }
    public void setParseStatus(String parseStatus) { this.parseStatus = parseStatus; }

    public String getParseError() { return parseError; }
    public void setParseError(String parseError) { this.parseError = parseError; }

    public String getRawText() { return rawText; }
    public void setRawText(String rawText) { this.rawText = rawText; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public BigDecimal getWorkYears() { return workYears; }
    public void setWorkYears(BigDecimal workYears) { this.workYears = workYears; }

    public String getEducation() { return education; }
    public void setEducation(String education) { this.education = education; }

    public String getSchool() { return school; }
    public void setSchool(String school) { this.school = school; }

    public String getMajor() { return major; }
    public void setMajor(String major) { this.major = major; }

    public String getWorkExperience() { return workExperience; }
    public void setWorkExperience(String workExperience) { this.workExperience = workExperience; }

    public String getSkills() { return skills; }
    public void setSkills(String skills) { this.skills = skills; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public LocalDateTime getCreateTime() { return createTime; }
    public void setCreateTime(LocalDateTime createTime) { this.createTime = createTime; }

    public LocalDateTime getUpdateTime() { return updateTime; }
    public void setUpdateTime(LocalDateTime updateTime) { this.updateTime = updateTime; }
}
