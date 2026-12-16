package com.example.briefdrop.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileBadgeHelperTest {

    private final FileBadgeHelper helper = new FileBadgeHelper();

    @Test
    void mapsKnownExtensionsToLabelsAndColors() {
        assertBadge("brief.pdf", "PDF", "red");
        assertBadge("sheet.xls", "XLS", "green");
        assertBadge("sheet.XLSX", "XLSX", "green");
        assertBadge("rows.csv", "CSV", "green");
        assertBadge("doc.doc", "DOC", "blue");
        assertBadge("doc.docx", "DOCX", "blue");
        assertBadge("image.png", "PNG", "purple");
        assertBadge("photo.jpg", "JPG", "purple");
        assertBadge("photo.jpeg", "JPEG", "purple");
        assertBadge("image.webp", "WEBP", "purple");
        assertBadge("logo.svg", "SVG", "indigo");
        assertBadge("audio.mp3", "MP3", "orange");
        assertBadge("audio.wav", "WAV", "orange");
        assertBadge("audio.m4a", "M4A", "orange");
        assertBadge("video.mp4", "MP4", "pink");
        assertBadge("clip.mov", "MOV", "pink");
        assertBadge("archive.zip", "ZIP", "amber");
        assertBadge("archive.rar", "RAR", "amber");
    }

    @Test
    void fallsBackToGenericFileBadge() {
        assertBadge("notes.txt", "FILE", "slate");
        assertBadge("README", "FILE", "slate");
        assertBadge(null, "FILE", "slate");
        assertBadge("ends.with.dot.", "FILE", "slate");
    }

    private void assertBadge(String filename, String expectedLabel, String expectedColor) {
        assertEquals(expectedLabel, helper.label(filename), filename + " label");
        assertEquals(expectedColor, helper.color(filename), filename + " color");
        assertEquals("bd-file-badge bd-file-badge-" + expectedColor,
            helper.badgeClass(filename), filename + " class");
    }
}
