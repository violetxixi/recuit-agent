package com.recruit.infra.ocr;

/**
 * 图片简历 OCR 适配器。P1 只定义契约，默认不启用。
 */
public interface OcrProvider {

    boolean available();

    /**
     * 识别图片中的文字；不可用时返回 null。
     */
    String extract(byte[] content, String mimeType);
}
