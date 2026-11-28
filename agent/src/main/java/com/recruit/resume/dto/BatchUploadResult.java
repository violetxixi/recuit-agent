package com.recruit.resume.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量上传简历的结果。
 * <p>
 * 逐个文件处理：成功的简历进入 items，失败的文件（类型不支持、文件损坏等）
 * 记录到 errors 并继续处理后续文件，避免一个坏文件导致整批失败。
 */
public class BatchUploadResult {

    private List<ResumeVO> items = new ArrayList<>();
    private List<String> errors = new ArrayList<>();

    public void addItem(ResumeVO item) {
        this.items.add(item);
    }

    public void addError(String error) {
        this.errors.add(error);
    }

    public List<ResumeVO> getItems() { return items; }
    public void setItems(List<ResumeVO> items) { this.items = items; }

    public List<String> getErrors() { return errors; }
    public void setErrors(List<String> errors) { this.errors = errors; }
}
