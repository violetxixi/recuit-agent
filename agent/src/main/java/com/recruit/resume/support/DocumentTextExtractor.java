package com.recruit.resume.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 文档文本抽取器：把 PDF / Word 字节流转成纯文本。
 * <p>
 * 说明：
 * <ul>
 *   <li>PDF 使用 PDFBox 3.x 的 {@code Loader.loadPDF} + {@code PDFTextStripper}；</li>
 *   <li>docx 使用 POI {@code XWPFDocument} + {@code XWPFWordExtractor}；</li>
 *   <li>doc 使用 POI {@code HWPFDocument} + {@code WordExtractor}（需 poi-scratchpad）；</li>
 *   <li>txt 直接按 UTF-8 读取（方便自测与纯文本简历）。</li>
 * </ul>
 * 本类只负责技术转换，异常统一包装成 {@link DocumentExtractException}，由上层决定如何提示。
 */
@Component
public class DocumentTextExtractor {

    private static final Logger log = LoggerFactory.getLogger(DocumentTextExtractor.class);

    /**
     * 抽取文本。
     *
     * @param extension 文件扩展名（不带点，大小写不敏感）
     * @param bytes     文件内容
     * @return 纯文本；空文档返回空串
     */
    public String extract(String extension, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new DocumentExtractException("文件内容为空");
        }
        String ext = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
        try {
            return switch (ext) {
                case "pdf" -> extractPdf(bytes);
                case "docx" -> extractDocx(bytes);
                case "doc" -> extractDoc(bytes);
                case "txt", "md" -> new String(bytes, StandardCharsets.UTF_8);
                default -> throw new DocumentExtractException("不支持的文件类型：" + extension);
            };
        } catch (DocumentExtractException e) {
            throw e;
        } catch (Exception e) {
            log.warn("文档文本抽取失败 ext={}: {}", ext, e.getMessage());
            throw new DocumentExtractException("文件解析失败：" + e.getMessage(), e);
        }
    }

    private String extractPdf(byte[] bytes) throws IOException {
        try (org.apache.pdfbox.pdmodel.PDDocument document =
                     org.apache.pdfbox.Loader.loadPDF(bytes)) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(document);
        }
    }

    private String extractDocx(byte[] bytes) throws IOException {
        try (InputStream in = new ByteArrayInputStream(bytes);
             org.apache.poi.xwpf.usermodel.XWPFDocument document =
                     new org.apache.poi.xwpf.usermodel.XWPFDocument(in)) {
            return new org.apache.poi.xwpf.extractor.XWPFWordExtractor(document).getText();
        }
    }

    private String extractDoc(byte[] bytes) throws IOException {
        try (InputStream in = new ByteArrayInputStream(bytes);
             org.apache.poi.hwpf.HWPFDocument document =
                     new org.apache.poi.hwpf.HWPFDocument(in)) {
            return new org.apache.poi.hwpf.extractor.WordExtractor(document).getText();
        }
    }

    /** 文本抽取异常：上层可捕获后转成业务提示 */
    public static class DocumentExtractException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public DocumentExtractException(String message) {
            super(message);
        }

        public DocumentExtractException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
