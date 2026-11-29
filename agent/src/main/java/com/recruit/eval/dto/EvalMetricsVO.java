package com.recruit.eval.dto;

/**
 * 评测核心指标。
 * <p>
 * 三个验收指标的统计口径：
 * <ul>
 *   <li><b>工具选择准确率</b>：已人工标注样本中 is_correct=1 的占比（无标注时为 0）；</li>
 *   <li><b>长任务 P95 耗时</b>：async_task 中已完成任务（finish_time 非空）的执行耗时 P95；</li>
 *   <li><b>写操作误触发率</b>：写工具调用中"执行失败"或"人工标注为选错工具"的占比。</li>
 * </ul>
 */
public class EvalMetricsVO {

    /** 工具调用总数 */
    private Long toolCallTotal;
    /** 已标注样本数 */
    private Long annotatedSamples;
    /** 标注正确的样本数 */
    private Long correctSamples;
    /** 工具选择准确率 0~1 */
    private Double toolSelectionAccuracy;

    /** 写操作调用总数 */
    private Long writeCallTotal;
    /** 写操作误触发次数（失败 + 标注为选错） */
    private Long writeMisfireCount;
    /** 写操作误触发率 0~1 */
    private Double writeMisfireRate;

    /** 已完成长任务样本数 */
    private Long longTaskSampleCount;
    /** 长任务执行耗时 P95（毫秒） */
    private Long longTaskP95Ms;

    public Long getToolCallTotal() { return toolCallTotal; }
    public void setToolCallTotal(Long toolCallTotal) { this.toolCallTotal = toolCallTotal; }

    public Long getAnnotatedSamples() { return annotatedSamples; }
    public void setAnnotatedSamples(Long annotatedSamples) { this.annotatedSamples = annotatedSamples; }

    public Long getCorrectSamples() { return correctSamples; }
    public void setCorrectSamples(Long correctSamples) { this.correctSamples = correctSamples; }

    public Double getToolSelectionAccuracy() { return toolSelectionAccuracy; }
    public void setToolSelectionAccuracy(Double toolSelectionAccuracy) { this.toolSelectionAccuracy = toolSelectionAccuracy; }

    public Long getWriteCallTotal() { return writeCallTotal; }
    public void setWriteCallTotal(Long writeCallTotal) { this.writeCallTotal = writeCallTotal; }

    public Long getWriteMisfireCount() { return writeMisfireCount; }
    public void setWriteMisfireCount(Long writeMisfireCount) { this.writeMisfireCount = writeMisfireCount; }

    public Double getWriteMisfireRate() { return writeMisfireRate; }
    public void setWriteMisfireRate(Double writeMisfireRate) { this.writeMisfireRate = writeMisfireRate; }

    public Long getLongTaskSampleCount() { return longTaskSampleCount; }
    public void setLongTaskSampleCount(Long longTaskSampleCount) { this.longTaskSampleCount = longTaskSampleCount; }

    public Long getLongTaskP95Ms() { return longTaskP95Ms; }
    public void setLongTaskP95Ms(Long longTaskP95Ms) { this.longTaskP95Ms = longTaskP95Ms; }
}
