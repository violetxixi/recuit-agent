package com.recruit.domain.enums;

/**
 * 工具风险等级。L0 只读，L1 草稿/内部写，L2 写操作/外发（单级审批），L3 高风险（双人复核）。
 */
public enum RiskLevel {
    L0(false, 60, 1000),
    L1(false, 30, 500),
    L2(true, 10, 200),
    L3(true, 3, 50);

    private final boolean needsApproval;
    private final int perMinute;
    private final int dailyQuota;

    RiskLevel(boolean needsApproval, int perMinute, int dailyQuota) {
        this.needsApproval = needsApproval;
        this.perMinute = perMinute;
        this.dailyQuota = dailyQuota;
    }

    public boolean needsApproval() {
        return needsApproval;
    }

    public boolean needsDualApproval() {
        return this == L3;
    }

    public int getPerMinute() {
        return perMinute;
    }

    public int getDailyQuota() {
        return dailyQuota;
    }

    public static RiskLevel of(String code) {
        try {
            return valueOf(code == null ? "L1" : code.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return L1;
        }
    }
}
