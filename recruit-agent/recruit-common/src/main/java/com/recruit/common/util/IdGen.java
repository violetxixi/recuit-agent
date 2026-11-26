package com.recruit.common.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 单号生成。
 */
public final class IdGen {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private IdGen() {
    }

    public static String taskNo() {
        return "T" + LocalDateTime.now().format(TS) + "-" + shortUuid();
    }

    public static String sessionNo() {
        return "S" + LocalDateTime.now().format(TS) + "-" + shortUuid();
    }

    public static String token() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public static String traceId() {
        return shortUuid();
    }

    private static String shortUuid() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
