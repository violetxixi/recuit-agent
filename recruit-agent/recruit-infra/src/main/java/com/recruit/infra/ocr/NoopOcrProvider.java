package com.recruit.infra.ocr;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 未配置 OCR 服务时的兜底实现：返回不可用，由业务层提示人工补录。
 */
@Slf4j
@Component
public class NoopOcrProvider implements OcrProvider {

    @Value("${recruit.ocr.enabled:false}")
    private boolean enabled;

    @Override
    public boolean available() {
        return enabled;
    }

    @Override
    public String extract(byte[] content, String mimeType) {
        log.info("OCR 未启用，跳过图片识别 mimeType={}", mimeType);
        return null;
    }
}
