package com.recruit.mailsync.dto;

/**
 * 一次同步的结果摘要。
 */
public class SyncResult {

    /** FULL / INCREMENTAL */
    private String mode;
    /** 本次新入库（含更新）邮件数 */
    private Integer fetched;
    private Long lastUid;
    private String message;

    public SyncResult() {
    }

    public SyncResult(String mode, Integer fetched, Long lastUid, String message) {
        this.mode = mode;
        this.fetched = fetched;
        this.lastUid = lastUid;
        this.message = message;
    }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public Integer getFetched() { return fetched; }
    public void setFetched(Integer fetched) { this.fetched = fetched; }

    public Long getLastUid() { return lastUid; }
    public void setLastUid(Long lastUid) { this.lastUid = lastUid; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
