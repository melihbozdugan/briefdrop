package com.example.briefdrop.conversion;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Small PDFBox helper shared by the conversion worker and AI client.
 */
final class PdfSupport {

    private static final long MAX_PAGE_PIXELS = 40_000_000L;
    private static final long MAX_PAGE_DIMENSION = 12_000L;

    private PdfSupport() {
    }

    static int pageCount(byte[] pdfBytes) throws IOException {
        try (PDDocument document = Loader.loadPDF(new RandomAccessReadBuffer(pdfBytes))) {
            return document.getNumberOfPages();
        }
    }

    static String extractText(byte[] pdfBytes) throws IOException {
        try (PDDocument document = Loader.loadPDF(new RandomAccessReadBuffer(pdfBytes))) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(document);
            return text == null ? "" : text;
        }
    }

    static List<byte[]> renderPages(byte[] pdfBytes, int maxPages, int dpi) throws IOException {
        List<byte[]> pages = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(new RandomAccessReadBuffer(pdfBytes))) {
            PDFRenderer renderer = new PDFRenderer(document);
            int count = Math.min(document.getNumberOfPages(), Math.max(1, maxPages));
            for (int i = 0; i < count; i++) {
                byte[] png = renderPage(document, renderer, i, dpi);
                if (png != null) {
                    pages.add(png);
                }
            }
        }
        return pages;
    }

    private static byte[] renderPage(PDDocument document, PDFRenderer renderer, int pageIndex, int dpi) {
        BufferedImage image = null;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = document.getPage(pageIndex);
            PDRectangle box = page.getCropBox();
            double scale = dpi / 72.0;
            long width = Math.round(box.getWidth() * scale);
            long height = Math.round(box.getHeight() * scale);
            if (width <= 0 || height <= 0
                    || width > MAX_PAGE_DIMENSION || height > MAX_PAGE_DIMENSION
                    || width * height > MAX_PAGE_PIXELS) {
                return null;
            }
            image = renderer.renderImageWithDPI(pageIndex, dpi, ImageType.RGB);
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        } finally {
            if (image != null) {
                image.flush();
            }
        }
    }
}
