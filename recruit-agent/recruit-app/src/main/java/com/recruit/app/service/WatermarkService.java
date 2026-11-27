package com.recruit.app.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.util.Matrix;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 下载水印（P0）：在导出/下载内容上叠加「操作人 + 工号 + 时间」。
 * 失败即拒绝下载（fail-closed），避免未加水印的文件流出。
 */
@Slf4j
@Service
public class WatermarkService {

    public byte[] apply(byte[] content, String fileName, String watermarkText) {
        String ext = extension(fileName);
        try {
            return switch (ext) {
                case "pdf" -> applyPdf(content, watermarkText);
                case "docx" -> applyDocx(content, watermarkText);
                case "png", "jpg", "jpeg" -> applyImage(content, ext, watermarkText);
                case "txt", "csv" -> applyText(content, watermarkText);
                default -> throw new IllegalStateException("暂不支持该文件类型的水印保护");
            };
        } catch (Exception e) {
            log.warn("水印处理失败 {}: {}", fileName, e.getMessage());
            throw new IllegalStateException("水印处理失败，已阻止下载: " + e.getMessage(), e);
        }
    }

    private byte[] applyPdf(byte[] content, String text) throws Exception {
        try (PDDocument document = Loader.loadPDF(content);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (PDPage page : document.getPages()) {
                try (PDPageContentStream stream = new PDPageContentStream(
                        document, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
                    stream.setNonStrokingColor(150, 150, 150);
                    stream.setFont(font, 10);
                    stream.beginText();
                    stream.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(35), 30, 30));
                    stream.showText(text);
                    stream.endText();
                }
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    private byte[] applyDocx(byte[] content, String text) throws Exception {
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(content));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFHeaderFooterPolicy policy = document.getHeaderFooterPolicy();
            if (policy == null) {
                policy = document.createHeaderFooterPolicy();
            }
            XWPFHeader header = policy.createHeader(XWPFHeaderFooterPolicy.DEFAULT);
            XWPFParagraph paragraph = header.createParagraph();
            XWPFRun run = paragraph.createRun();
            run.setText(text);
            run.setColor("999999");
            run.setFontSize(9);
            document.write(out);
            return out.toByteArray();
        }
    }

    private byte[] applyImage(byte[] content, String ext, String text) throws Exception {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(content));
        if (image == null) {
            throw new IllegalStateException("无法解析图片内容");
        }
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setColor(new Color(160, 160, 160, 140));
            graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, Math.max(12, image.getWidth() / 60)));
            graphics.rotate(Math.toRadians(-30), image.getWidth() / 2.0, image.getHeight() / 2.0);
            graphics.drawString(text, image.getWidth() / 8, image.getHeight() / 2);
        } finally {
            graphics.dispose();
        }
        String format = "png".equals(ext) ? "png" : "jpg";
        if ("jpg".equals(format)) {
            BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(),
                    BufferedImage.TYPE_INT_RGB);
            Graphics2D copy = rgb.createGraphics();
            copy.setColor(Color.WHITE);
            copy.fillRect(0, 0, image.getWidth(), image.getHeight());
            copy.drawImage(image, 0, 0, null);
            copy.dispose();
            image = rgb;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    private byte[] applyText(byte[] content, String text) {
        String body = new String(content, StandardCharsets.UTF_8);
        return (text + System.lineSeparator() + body).getBytes(StandardCharsets.UTF_8);
    }

    private String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
