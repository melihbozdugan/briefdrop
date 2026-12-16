package com.example.briefdrop.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SvgSanitizerTest {

    private final SvgSanitizer sanitizer = new SvgSanitizer();

    @Test
    void removesScriptsHandlersAndDangerousUrls() {
        String payload = "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\">"
            + "<script type=\"text/javascript\">alert('xss')</script>"
            + "<g onmouseover=\"alert(2)\">"
            + "<a href=\"javascript:alert(3)\"><rect width=\"5\" height=\"5\"/></a>"
            + "<image xlink:href=\"data:text/html,&lt;script&gt;alert(4)&lt;/script&gt;\"/>"
            + "<use src=\"vbscript:msgbox(1)\"/>"
            + "</g>"
            + "<foreignObject><p xmlns=\"http://www.w3.org/1999/xhtml\">bad</p></foreignObject>"
            + "<iframe src=\"https://example.com\"></iframe>"
            + "<object data=\"x\"></object>"
            + "<embed src=\"x\"/>"
            + "</svg>";

        String clean = new String(sanitizer.sanitize(payload), StandardCharsets.UTF_8);
        String lower = clean.toLowerCase();

        assertTrue(clean.contains("<svg"));
        assertTrue(clean.contains("<rect"));
        assertFalse(lower.contains("<script"));
        assertFalse(lower.contains("onload"));
        assertFalse(lower.contains("onmouseover"));
        assertFalse(lower.contains("javascript:"));
        assertFalse(lower.contains("vbscript:"));
        assertFalse(lower.contains("data:text/html"));
        assertFalse(lower.contains("foreignobject"));
        assertFalse(lower.contains("<iframe"));
        assertFalse(lower.contains("<object"));
        assertFalse(lower.contains("<embed"));
    }

    @Test
    void stripsDoctypeAndEntityDeclarationsBeforeParsing() {
        String payload = "<?xml version=\"1.0\"?>"
            + "<!DOCTYPE svg [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
            + "<svg xmlns=\"http://www.w3.org/2000/svg\">"
            + "<text>Safe</text>"
            + "</svg>";

        String clean = new String(sanitizer.sanitize(payload), StandardCharsets.UTF_8);
        String lower = clean.toLowerCase();

        assertTrue(clean.contains("<text>Safe</text>"));
        assertFalse(lower.contains("<!doctype"));
        assertFalse(lower.contains("<!entity"));
        assertFalse(lower.contains("file:///etc/passwd"));
    }

    @Test
    void acceptsSafeSvgAndKeepsAttributes() {
        String payload = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\">"
            + "<path d=\"M0 0 L10 10\" stroke=\"#000\" fill=\"none\"/>"
            + "</svg>";

        String clean = new String(sanitizer.sanitize(payload), StandardCharsets.UTF_8);
        assertTrue(clean.contains("viewBox=\"0 0 10 10\""));
        assertTrue(clean.contains("stroke=\"#000\""));
    }

    @Test
    void rejectsNonSvgRootAndMalformedXml() {
        assertThrows(IllegalArgumentException.class,
            () -> sanitizer.sanitize("<html><body>nope</body></html>"));
        assertThrows(IllegalArgumentException.class,
            () -> sanitizer.sanitize("<svg><rect></svg>"));
        assertThrows(IllegalArgumentException.class,
            () -> sanitizer.sanitize("not xml at all"));
    }
}
