package com.recruit.infra.ocr;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 未配置 OCR 服务时的兜底实现：返回不可用，由业务层提示人工补录。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "recruit.ocr.provider", havingValue = "noop", matchIfMissing = true)
public class NoopOcrProvider implements OcrProvider {

    @Override
    public boolean available() {
        // noop 实现不具备识别能力；启用 OCR 请设置 recruit.ocr.provider=http
        return false;
    }

    @Override
    public String extract(byte[] content, String mimeType) {
        log.info("OCR 未启用，跳过图片识别 mimeType={}", mimeType);
        return null;
    }
}
