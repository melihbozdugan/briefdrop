package com.example.briefdrop.service;

import org.springframework.stereotype.Service;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Strict allow-by-sanitisation helper for client-uploaded SVG files.
 *
 * <p>The file is parsed as XML (DTD/entity declarations are stripped before
 * parsing and external entity resolution is disabled), the root element must
 * be {@code <svg>}, then active content is removed: script/foreignObject/
 * iframe/object/embed elements, every {@code on*} event attribute and any
 * dangerous URL in {@code href}, {@code xlink:href} or {@code src}.</p>
 */
@Service
public class SvgSanitizer {

    private static final Set<String> FORBIDDEN_ELEMENTS = Set.of(
        "script", "foreignobject", "iframe", "object", "embed");

    private static final Set<String> URL_ATTRIBUTES = Set.of(
        "href", "src");

    /**
     * Sanitize raw UTF-8 SVG bytes and return clean UTF-8 SVG bytes.
     *
     * @throws IllegalArgumentException when the content is not a valid SVG document
     */
    public byte[] sanitize(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0) {
            throw new IllegalArgumentException("Invalid SVG: empty file");
        }
        return sanitize(new String(rawBytes, StandardCharsets.UTF_8));
    }

    /**
     * Sanitize SVG text and return clean UTF-8 SVG bytes.
     *
     * @throws IllegalArgumentException when the content is not a valid SVG document
     */
    public byte[] sanitize(String svgContent) {
        if (svgContent == null || svgContent.isBlank()) {
            throw new IllegalArgumentException("Invalid SVG: empty file");
        }

        String cleaned = stripBom(svgContent);
        cleaned = stripDoctypeDeclarations(cleaned);
        cleaned = stripEntityDeclarations(cleaned);

        Document document;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setValidating(false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            setFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true);
            setFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true);
            setFeature(factory, "http://xml.org/sax/features/external-general-entities", false);
            setFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false);
            setFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);

            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
            builder.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException exception) {
                    // Warnings do not make an SVG invalid.
                }

                @Override
                public void error(SAXParseException exception) throws SAXParseException {
                    throw exception;
                }

                @Override
                public void fatalError(SAXParseException exception) throws SAXParseException {
                    throw exception;
                }
            });
            document = builder.parse(new InputSource(new StringReader(cleaned)));
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid SVG file", e);
        }

        Element root = document.getDocumentElement();
        if (root == null || !"svg".equalsIgnoreCase(localName(root.getNodeName()))) {
            throw new IllegalArgumentException("Invalid SVG: root element must be <svg>");
        }

        sanitizeElement(root);

        try {
            TransformerFactory transformerFactory = TransformerFactory.newInstance();
            setFeature(transformerFactory, XMLConstants.FEATURE_SECURE_PROCESSING, true);
            setAttribute(transformerFactory, XMLConstants.ACCESS_EXTERNAL_DTD, "");
            setAttribute(transformerFactory, XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");

            Transformer transformer = transformerFactory.newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
            transformer.setOutputProperty(OutputKeys.INDENT, "no");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            transformer.transform(new DOMSource(document), new StreamResult(out));
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid SVG file", e);
        }
    }

    private void sanitizeElement(Element element) {
        List<Node> toRemove = new ArrayList<>();
        Node child = element.getFirstChild();
        while (child != null) {
            Node next = child.getNextSibling();
            if (child.getNodeType() == Node.ELEMENT_NODE) {
                Element childElement = (Element) child;
                if (FORBIDDEN_ELEMENTS.contains(localName(childElement.getNodeName()))) {
                    toRemove.add(child);
                } else {
                    sanitizeElement(childElement);
                }
            } else if (child.getNodeType() == Node.COMMENT_NODE
                    || child.getNodeType() == Node.PROCESSING_INSTRUCTION_NODE) {
                toRemove.add(child);
            }
            child = next;
        }
        for (Node node : toRemove) {
            element.removeChild(node);
        }

        NamedNodeMap attributes = element.getAttributes();
        List<String> attributesToRemove = new ArrayList<>();
        for (int i = 0; i < attributes.getLength(); i++) {
            Attr attribute = (Attr) attributes.item(i);
            String name = attribute.getName();
            String lowerName = name.toLowerCase(Locale.ROOT);
            String value = attribute.getValue();

            if (lowerName.startsWith("on")) {
                attributesToRemove.add(name);
                continue;
            }

            String local = localName(lowerName);
            boolean isUrlAttribute = URL_ATTRIBUTES.contains(lowerName)
                || URL_ATTRIBUTES.contains(local)
                || lowerName.endsWith(":href");
            if (isUrlAttribute && isDangerousUrl(value)) {
                attributesToRemove.add(name);
                continue;
            }

            if ("style".equals(lowerName) && isDangerousStyle(value)) {
                attributesToRemove.add(name);
            }
        }
        for (String name : attributesToRemove) {
            element.removeAttribute(name);
        }
    }

    private boolean isDangerousUrl(String value) {
        String normalized = normalize(value);
        return normalized.contains("javascript:")
            || normalized.contains("vbscript:")
            || normalized.contains("data:text/html");
    }

    private boolean isDangerousStyle(String value) {
        String normalized = normalize(value);
        return normalized.contains("javascript:")
            || normalized.contains("vbscript:")
            || normalized.contains("data:text/html")
            || normalized.contains("expression(");
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c > '\u0020' && c != '\u007F') {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static String localName(String name) {
        if (name == null) {
            return "";
        }
        int colon = name.lastIndexOf(':');
        String local = colon >= 0 ? name.substring(colon + 1) : name;
        return local.toLowerCase(Locale.ROOT);
    }

    private static String stripBom(String value) {
        return value.startsWith("\uFEFF") ? value.substring(1) : value;
    }

    /**
     * Removes every {@code <!DOCTYPE ...>} declaration, including a bracketed
     * internal subset, so the parser never sees a DTD or entity declaration.
     */
    private static String stripDoctypeDeclarations(String value) {
        StringBuilder out = new StringBuilder(value.length());
        int index = 0;
        while (index < value.length()) {
            int start = indexOfIgnoreCase(value, "<!DOCTYPE", index);
            if (start < 0) {
                out.append(value, index, value.length());
                break;
            }
            out.append(value, index, start);
            boolean inSubset = false;
            int cursor = start + "<!DOCTYPE".length();
            while (cursor < value.length()) {
                char c = value.charAt(cursor);
                if (c == '[') {
                    inSubset = true;
                } else if (c == ']') {
                    inSubset = false;
                } else if (c == '>' && !inSubset) {
                    cursor++;
                    break;
                }
                cursor++;
            }
            index = cursor;
        }
        return out.toString();
    }

    /** Removes any standalone {@code <!ENTITY ...>} declarations. */
    private static String stripEntityDeclarations(String value) {
        StringBuilder out = new StringBuilder(value.length());
        int index = 0;
        while (index < value.length()) {
            int start = indexOfIgnoreCase(value, "<!ENTITY", index);
            if (start < 0) {
                out.append(value, index, value.length());
                break;
            }
            out.append(value, index, start);
            int cursor = start + "<!ENTITY".length();
            char quote = 0;
            while (cursor < value.length()) {
                char c = value.charAt(cursor);
                if (quote != 0) {
                    if (c == quote) {
                        quote = 0;
                    }
                } else if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '>') {
                    cursor++;
                    break;
                }
                cursor++;
            }
            index = cursor;
        }
        return out.toString();
    }

    private static int indexOfIgnoreCase(String value, String needle, int fromIndex) {
        int limit = value.length() - needle.length();
        for (int i = Math.max(0, fromIndex); i <= limit; i++) {
            if (value.regionMatches(true, i, needle, 0, needle.length())) {
                return i;
            }
        }
        return -1;
    }

    private static void setFeature(DocumentBuilderFactory factory, String feature, boolean enabled) {
        try {
            factory.setFeature(feature, enabled);
        } catch (Exception ignored) {
            // Feature is best-effort; unsupported flags are covered by the secure defaults below.
        }
    }

    private static void setFeature(TransformerFactory factory, String feature, boolean enabled) {
        try {
            factory.setFeature(feature, enabled);
        } catch (Exception ignored) {
            // Secure processing may already be enabled by default.
        }
    }

    private static void setAttribute(TransformerFactory factory, String name, String value) {
        try {
            factory.setAttribute(name, value);
        } catch (Exception ignored) {
            // Attribute may be unsupported on some JAXP implementations.
        }
    }
}
