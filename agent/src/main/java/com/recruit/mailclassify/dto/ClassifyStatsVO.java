package com.recruit.mailclassify.dto;

/**
 * 分类效果统计：自动通过 / 待审核 / 已审核数量，以及自动分类相对人工标注的准确率。
 */
public class ClassifyStatsVO {

    /** 当前用户全部分类记录数 */
    private long total;
    /** 自动通过（规则/模型高置信） */
    private long autoApproved;
    /** 待人工审核 */
    private long pendingReview;
    /** 已人工审核 */
    private long manualReviewed;
    /** 判定为简历的邮件数（含自动与人工） */
    private long resumeCount;
    /** 判定为非简历的邮件数 */
    private long nonResumeCount;
    /** 自动判定准确率（仅统计"AI 给出过初步结论且已人工审核"的样本），无样本时为 null */
    private Double autoAccuracy;
    /** 参与准确率计算的样本数 */
    private long accuracySample;
    /** 平均分类耗时（毫秒） */
    private Double avgCostMs;

    public long getTotal() { return total; }
    public void setTotal(long total) { this.total = total; }

    public long getAutoApproved() { return autoApproved; }
    public void setAutoApproved(long autoApproved) { this.autoApproved = autoApproved; }

    public long getPendingReview() { return pendingReview; }
    public void setPendingReview(long pendingReview) { this.pendingReview = pendingReview; }

    public long getManualReviewed() { return manualReviewed; }
    public void setManualReviewed(long manualReviewed) { this.manualReviewed = manualReviewed; }

    public long getResumeCount() { return resumeCount; }
    public void setResumeCount(long resumeCount) { this.resumeCount = resumeCount; }

    public long getNonResumeCount() { return nonResumeCount; }
    public void setNonResumeCount(long nonResumeCount) { this.nonResumeCount = nonResumeCount; }

    public Double getAutoAccuracy() { return autoAccuracy; }
    public void setAutoAccuracy(Double autoAccuracy) { this.autoAccuracy = autoAccuracy; }

    public long getAccuracySample() { return accuracySample; }
    public void setAccuracySample(long accuracySample) { this.accuracySample = accuracySample; }

    public Double getAvgCostMs() { return avgCostMs; }
    public void setAvgCostMs(Double avgCostMs) { this.avgCostMs = avgCostMs; }
}
