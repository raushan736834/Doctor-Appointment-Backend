package com.harsh.AppointDoctor.Services;

import java.io.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class TextPdf {
    private static final int FONT_SIZE = 11;
    private static final int LINE_HEIGHT = 17;

    static byte[] render(String title, List<String> paragraphs) {
        try (var document = new PDDocument();
             var fontFile = TextPdf.class.getResourceAsStream("/fonts/DejaVuSans.ttf");
             var bytes = new ByteArrayOutputStream()) {
            var font = PDType0Font.load(document, Objects.requireNonNull(fontFile));
            var width = PDRectangle.A4.getWidth() - 96;
            var lines = new ArrayList<String>();
            for (var paragraph : paragraphs) {
                for (var line : paragraph.split("\\R", -1)) {
                    wrap(line, font, width, lines);
                }
            }
            for (int start = 0; start < lines.size(); start += 39) {
                var page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (var stream = new PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(font, FONT_SIZE);
                    stream.setLeading(LINE_HEIGHT);
                    stream.newLineAtOffset(48, 790);
                    stream.showText("HeyDoctor  |  " + title + "  |  Page " + (start / 39 + 1));
                    stream.newLine();
                    stream.newLine();
                    for (int i = start; i < Math.min(lines.size(), start + 39); i++) {
                        stream.showText(lines.get(i));
                        stream.newLine();
                    }
                    stream.endText();
                }
            }
            document.save(bytes);
            return bytes.toByteArray();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The PDF font does not support a character in this document");
        } catch (IOException e) {
            throw new IllegalStateException("PDF could not be generated", e);
        }
    }

    private static void wrap(String line, PDType0Font font, float limit, List<String> lines) throws IOException {
        var current = new StringBuilder();
        float width = 0;
        for (var word : line.replace('\t', ' ').strip().split(" +")) {
            float wordWidth = measure(font, word);
            float gap = current.isEmpty() ? 0 : measure(font, " ");
            if (!current.isEmpty() && width + gap + wordWidth > limit) {
                lines.add(current.toString());
                current.setLength(0);
                width = 0;
                gap = 0;
            }
            if (gap > 0) current.append(' ');
            width += gap;
            for (int offset = 0; offset < word.length();) {
                int point = word.codePointAt(offset);
                String character = Character.toString(point);
                float size = measure(font, character);
                if (width + size > limit && !current.isEmpty()) {
                    lines.add(current.toString());
                    current.setLength(0);
                    width = 0;
                }
                current.append(character);
                width += size;
                offset += Character.charCount(point);
            }
        }
        lines.add(current.toString());
    }

    private static float measure(PDType0Font font, String text) throws IOException {
        return font.getStringWidth(text) * FONT_SIZE / 1000;
    }
}
