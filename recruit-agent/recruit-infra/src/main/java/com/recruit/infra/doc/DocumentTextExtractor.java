package com.recruit.infra.doc;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/**
 * 简历文本抽取：PDF / DOCX 优先，其他格式按 UTF-8 文本兜底。
 * TODO(假设)：旧版 .doc 需引入 poi-scratchpad，P0 暂按纯文本处理并在 UI 提示人工复核。
 */
@Slf4j
@Component
public class DocumentTextExtractor {

    public String extract(byte[] content, String fileName) {
        if (content == null || content.length == 0) {
            return "";
        }
        String ext = extension(fileName);
        try {
            return switch (ext) {
                case "pdf" -> extractPdf(content);
                case "docx" -> extractDocx(content);
                default -> new String(content, StandardCharsets.UTF_8);
            };
        } catch (Exception e) {
            log.warn("文档文本抽取失败 {}: {}", fileName, e.getMessage());
            return "";
        }
    }

    private String extractPdf(byte[] content) throws Exception {
        try (PDDocument document = Loader.loadPDF(content)) {
            return new PDFTextStripper().getText(document);
        }
    }

    private String extractDocx(byte[] content) throws Exception {
        StringBuilder text = new StringBuilder();
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(content))) {
            document.getParagraphs().forEach(p -> text.append(p.getText()).append('\n'));
            for (XWPFTable table : document.getTables()) {
                table.getRows().forEach(row -> row.getTableCells()
                        .forEach(cell -> text.append(cell.getText()).append(' ')));
                text.append('\n');
            }
        }
        return text.toString();
    }

    private String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase();
    }
}
