package com.recruit.conversation.dto;

import java.util.List;

/**
 * 通用分页返回结构。
 * <p>
 * page/size 为请求参数（已做边界收敛）；total 为符合条件的总条数；records 为当前页数据。
 */
public class PageResult<T> {

    private long page;
    private long size;
    private long total;
    private long pages;
    private List<T> records;

    public PageResult() {
    }

    public PageResult(long page, long size, long total, List<T> records) {
        this.page = page;
        this.size = size;
        this.total = total;
        this.records = records;
        this.pages = size <= 0 ? 0 : (total + size - 1) / size;
    }

    public long getPage() { return page; }
    public void setPage(long page) { this.page = page; }

    public long getSize() { return size; }
    public void setSize(long size) { this.size = size; }

    public long getTotal() { return total; }
    public void setTotal(long total) { this.total = total; }

    public long getPages() { return pages; }
    public void setPages(long pages) { this.pages = pages; }

    public List<T> getRecords() { return records; }
    public void setRecords(List<T> records) { this.records = records; }
}
