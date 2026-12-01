package com.recruit.llm.dto;

/**
 * 聊天附件上传结果。
 */
public class ChatAttachmentVO {

    private Long id;
    private String fileName;
    private String fileType;
    private Long fileSize;
    private String preview;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }

    public String getFileType() { return fileType; }
    public void setFileType(String fileType) { this.fileType = fileType; }

    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }

    public String getPreview() { return preview; }
    public void setPreview(String preview) { this.preview = preview; }
}
