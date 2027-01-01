/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.doxia.module.xdoc;

import javax.inject.Inject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.Iterator;
import java.util.regex.Pattern;

import org.apache.commons.io.IOUtils;
import org.apache.maven.doxia.parser.AbstractParser;
import org.apache.maven.doxia.parser.AbstractParserTest;
import org.apache.maven.doxia.parser.ParseException;
import org.apache.maven.doxia.sink.Sink;
import org.apache.maven.doxia.sink.SinkEventAttributeSet;
import org.apache.maven.doxia.sink.impl.SinkEventElement;
import org.apache.maven.doxia.sink.impl.SinkEventTestingSink;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.codehaus.plexus.testing.PlexusExtension.getBasedir;
import static org.codehaus.plexus.testing.PlexusExtension.getTestFile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author <a href="mailto:jason@maven.org">Jason van Zyl</a>
 * @author <a href="mailto:evenisse@codehaus.org">Emmanuel Venisse</a>
 * @since 1.0
 */
class XdocParserTest extends AbstractParserTest {
    @Inject
    private XdocParser parser;

    @BeforeEach
    protected void setUp() throws Exception {
        // AbstractXmlParser.CachedFileEntityResolver downloads DTD/XSD files in ${java.io.tmpdir}
        // Be sure to delete them
        String tmpDir = System.getProperty("java.io.tmpdir");

        final Pattern xsdFilePattern = Pattern.compile("(xdoc\\-.*|xml)\\.xsd");

        File[] xsdFiles = new File(tmpDir)
                .listFiles(pathname -> pathname.isFile()
                        && xsdFilePattern.matcher(pathname.getName()).matches());

        assertNotNull(xsdFiles);
        for (File xsdFile : xsdFiles) {
            xsdFile.delete();
        }
    }

    protected String outputExtension() {
        return "xml";
    }

    protected AbstractParser createParser() {
        return parser;
    }

    @Test
    void snippetMacro() throws Exception {
        try (Writer output = getTestWriter("macro");
                Reader reader = getTestReader("macro")) {
            Sink sink = new XdocSink(output);
            createParser().parse(reader, sink);
            sink.close();
        }

        File f = getTestFile(getBasedir(), outputBaseDir() + getOutputDir() + "macro.xml");
        assertTrue(f.exists(), "The file " + f.getAbsolutePath() + " was not created");

        String content;
        try (Reader reader = new InputStreamReader(Files.newInputStream(f.toPath()), Charset.defaultCharset())) {
            content = IOUtils.toString(reader);
        }

        assertTrue(content.contains("&lt;modelVersion&gt;4.0.0&lt;/modelVersion&gt;"));
    }

    @Test
    void tocMacro() throws Exception {
        try (Writer output = getTestWriter("toc");
                Reader reader = getTestReader("toc")) {
            Sink sink = new XdocSink(output);
            createParser().parse(reader, sink);
            sink.close();
        }

        File f = getTestFile(getBasedir(), outputBaseDir() + getOutputDir() + "toc.xml");
        assertTrue(f.exists(), "The file " + f.getAbsolutePath() + " was not created");

        String content;
        try (Reader reader = new InputStreamReader(Files.newInputStream(f.toPath()), Charset.defaultCharset())) {
            content = IOUtils.toString(reader);
        }

        // No section, only subsection 1 and 2
        assertTrue(content.contains("<a href=\"#Section_11\">Section 11</a>"));
        assertFalse(content.contains("<a href=\"#Section_1211\">Section 1211</a>"));
    }

    private Iterator<SinkEventElement> parseText(String text) throws ParseException {
        SinkEventTestingSink sink = new SinkEventTestingSink();

        parser.parse(text, sink);

        return sink.getEventList().iterator();
    }

    @Test
    void headEventsList() throws Exception {
        String text = "<document>"
                + "<properties><title>title</title>"
                + "<!-- Test comment: DOXIA-312 -->"
                + "<author email=\"a@b.c\">John Doe</author></properties>"
                + "<head>"
                + "<meta name=\"security\" content=\"low\"/>"
                + "<base href=\"http://maven.apache.org/\"/>"
                + "</head>"
                + "<body></body></document>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkStartsWith(it, "head", "title", "text", "title_", "comment", "author", "text", "author_");

        SinkEventElement unknown = it.next();
        assertEquals("unknown", unknown.getName());
        assertEquals("meta", unknown.getArgs()[0]);

        unknown = it.next();
        assertEquals("unknown", unknown.getName());
        assertEquals("base", unknown.getArgs()[0]);

        assertSinkEquals(it, "head_", "body", "body_");

        // DOXIA-359
        text = "<document>"
                + "<properties><title>properties title</title></properties>"
                + "<head><title>head title</title></head>"
                + "<body></body></document>";

        it = parseText(text);

        assertSinkStartsWith(it, "head", "title");

        SinkEventElement title = it.next();
        assertEquals("text", title.getName());
        assertEquals("properties title", title.getArgs()[0]);

        assertSinkEquals(it, "title_", "head_", "body", "body_");
    }

    @Test
    void metadataElementsInHeadDoNotLogWarnings() throws Exception {
        String text = "<document><head>"
                + "<base href=\"https://maven.apache.org/errors\"/>"
                + "<link rel=\"stylesheet\" href=\"https://maven.apache.org/css/site.css\"/>"
                + "</head><body></body></document>";

        // slf4j-simple logs to System.err
        PrintStream originalErr = System.err;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        Iterator<SinkEventElement> it;
        try {
            System.setErr(new PrintStream(log, true));
            it = parseText(text);
        } finally {
            System.setErr(originalErr);
        }

        assertFalse(log.toString().contains("Unrecognized xdoc tag"), log::toString);
        assertSinkStartsWith(it, "head");
        for (String element : new String[] {"base", "link"}) {
            SinkEventElement unknown = it.next();
            assertEquals("unknown", unknown.getName());
            assertEquals(element, unknown.getArgs()[0]);
        }
        assertSinkEquals(it, "head_", "body", "body_");
    }

    @Test
    void documentBodyEventsList() throws Exception {
        String text = "<document><body></body></document>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkEquals(it, "body", "body_");
    }

    @Test
    void sectionEventsList() throws Exception {
        String text = "<section name=\"sec 1\"><subsection name=\"sub 1\"></subsection></section>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkEquals(
                it,
                "section1",
                "sectionTitle1",
                "text",
                "sectionTitle1_",
                "section2",
                "sectionTitle2",
                "text",
                "sectionTitle2_",
                "section2_",
                "section1_");
    }

    @Test
    void sectionAttributes() throws Exception {
        // DOXIA-448
        String text = "<section name=\"section name\" class=\"foo\" id=\"bar\"></section>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkStartsWith(it, "anchor", "anchor_");

        SinkEventElement next = it.next();
        assertEquals("section1", next.getName());
        SinkEventAttributeSet set = (SinkEventAttributeSet) next.getArgs()[0];
        assertEquals(3, set.getAttributeCount());
        assertTrue(set.containsAttribute("name", "section name"));
        assertTrue(set.containsAttribute("class", "foo"));
        assertTrue(set.containsAttribute("id", "bar"));

        next = it.next();
        assertEquals("sectionTitle1", next.getName());
        assertNull(next.getArgs()[0]);

        assertSinkEquals(it, "text", "sectionTitle1_", "section1_");
    }

    @Test
    void nestedSectionsEventsList() throws Exception {
        // DOXIA-241
        String text = "<section name=\"section\"><h5>h5</h5><subsection name=\"subsection\"></subsection></section>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkEquals(
                it,
                "section1",
                "sectionTitle1",
                "text",
                "sectionTitle1_",
                "section2",
                "section3",
                "section4",
                "section5",
                "sectionTitle5",
                "text",
                "sectionTitle5_",
                "section5_",
                "section4_",
                "section3_",
                "section2_",
                "section2",
                "sectionTitle2",
                "text",
                "sectionTitle2_",
                "section2_",
                "section1_");
    }

    @Test
    void sourceEventsList() throws Exception {
        String text = "<source><a href=\"what.html\">what</a></source>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkEquals(it, "verbatim", "link", "text", "link_", "verbatim_");

        text = "<source><![CDATA[<a href=\"what.html\">what</a>]]></source>";
        it = parseText(text);

        assertSinkEquals(it, "verbatim", "text", "verbatim_");

        text = "<source><![CDATA[<source>what</source>]]></source>";
        it = parseText(text);

        assertSinkEquals(it, "verbatim", "text", "verbatim_");
    }

    @Test
    void nestedSourceYieldsSingleVerbatim() throws Exception {
        // a POM snippet without CDATA, whose configuration contains a source element
        String text = "<div><source>a<source>1.5</source>b</source><p>after</p></div>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkEquals(
                it,
                "division",
                "verbatim",
                "text",
                "text",
                "text",
                "verbatim_",
                "paragraph",
                "text",
                "paragraph_",
                "division_");
    }

    @Test
    void sourceContainingDTD() throws Exception {
        String text = "<source><![CDATA[" + "<!DOCTYPE web-app PUBLIC "
                + "\"-//Sun Microsystems, Inc.//DTD Web Application 2.2//EN\""
                + " \"http://java.sun.com/j2ee/dtds/web-app_2.2.dtd\">"
                + "]]></source>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkEquals(it, "verbatim", "text", "verbatim_");
    }

    @Test
    void preEOL() throws Exception {
        // test EOLs within <source>: the sink MUST receive a text event for the EOL
        String text = "<source><a href=\"what.html\">what</a>" + EOL + "<a href=\"what.html\">what</a></source>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkEquals(it, "verbatim", "link", "text", "link_", "text", "link", "text", "link_", "verbatim_");
    }

    /**
     * Test section with ids.
     */
    @Test
    void sectionIdAnchor() throws Exception {
        String text = "<section name=\"test\" id=\"test-id\">This is a test."
                + "<subsection name=\"sub-test\" id=\"sub-id\">Sub-section</subsection></section>";

        Iterator<SinkEventElement> it = parseText(text);

        assertSinkEquals(it.next(), "anchor", "test-id", null);

        assertSinkStartsWith(it, "anchor_", "section1", "sectionTitle1", "text", "sectionTitle1_", "text");

        assertSinkEquals(it.next(), "anchor", "sub-id", null);

        assertSinkEquals(
                it, "anchor_", "section2", "sectionTitle2", "text", "sectionTitle2_", "text", "section2_", "section1_");
    }

    /**
     * Test script block.
     */
    @Test
    void javaScript() throws Exception {
        String text = "<script type=\"text/javascript\"><![CDATA[alert(\"Hello!\");]]></script>";

        Iterator<SinkEventElement> it = parseText(text);
        assertSinkEquals(it, "unknown", "unknown", "unknown");
    }

    /**
     * Test unknown tags.
     */
    @Test
    void unknown() throws Exception {
        String text = "<applet><param name=\"name\" value=\"value\"/><unknown/></applet>";

        Iterator<SinkEventElement> it = parseText(text);
        assertSinkEquals(it, "unknown", "unknown", "unknown", "unknown", "unknown");
    }

    /**
     * Test invalid macro tags.
     */
    @Test
    void macroExceptions() {
        SinkEventTestingSink sink = new SinkEventTestingSink();
        assertParseException(sink, "<macro/>");
        assertParseException(sink, "<macro name=\"\"/>");
        assertParseException(sink, "<macro name=\"name\"><param name=\"\" value=\"value\"/></macro>");
        assertParseException(sink, "<macro name=\"name\"><param name=\"name\" value=\"\"/></macro>");
        assertParseException(sink, "<macro name=\"name\"><param value=\"value\"/></macro>");
        assertParseException(sink, "<macro name=\"name\"><param name=\"name\"/></macro>");
        assertParseException(sink, "<macro name=\"unknown\"></macro>");
    }

    private void assertParseException(Sink sink, String text) {
        assertThrows(ParseException.class, () -> parser.parse(text, sink), "Should not be parseable: '" + text + "'");
    }

    @Test
    void entities() throws Exception {
        final String text = "<!DOCTYPE test [<!ENTITY foo \"&#x159;\"><!ENTITY tritPos  \"&#x1d7ed;\">]>"
                + "<section name=\"&amp;&foo;&tritPos;\"><p>&amp;&foo;&tritPos;</p></section>";

        SinkEventTestingSink sink = new SinkEventTestingSink();

        parser.setValidate(false);
        parser.parse(text, sink);

        Iterator<SinkEventElement> it = sink.getEventList().iterator();

        assertSinkStartsWith(it, "section1", "sectionTitle1");

        assertSinkEquals(it.next(), "text", "&\u0159\uD835\uDFED", null);

        assertSinkStartsWith(it, "sectionTitle1_", "paragraph");

        assertSinkEquals(it.next(), "text", "&", null);

        assertSinkEquals(it.next(), "text", "\u0159", null);

        assertSinkEquals(it.next(), "text", "\uD835\uDFED", null);

        assertSinkEquals(it, "paragraph_", "section1_");
    }

    @Test
    void plainTextEntity() throws Exception {
        // #1140: a DOCTYPE entity whose value is plain text, not a character reference, was silently dropped
        final String text = "<!DOCTYPE test ["
                + "<!ENTITY product \"Acme Widget\">"
                + "<!ENTITY padded \"  Acme  \">"
                + "<!ENTITY ext SYSTEM \"file:///etc/passwd\">"
                + "]><p>&product;|&padded;|&ext;</p>";

        SinkEventTestingSink sink = new SinkEventTestingSink();

        parser.setValidate(false);
        parser.parse(text, sink);

        Iterator<SinkEventElement> it = sink.getEventList().iterator();

        assertSinkStartsWith(it, "paragraph");

        assertSinkEquals(it.next(), "text", "Acme Widget", null);
        assertSinkEquals(it.next(), "text", "|", null);
        assertSinkEquals(it.next(), "text", "  Acme  ", null);
        assertSinkEquals(it.next(), "text", "|", null);
        assertSinkEquals(it.next(), "text", null, null);

        assertSinkEquals(it, "paragraph_");
    }

    @Test
    void styleWithCData() throws Exception {
        // DOXIA-449
        final String text = "<style type=\"text/css\">\n" + "<![CDATA[\n"
                + "h2 {\n"
                + "font-size: 50px;\n"
                + "}\n"
                + "]]>\n"
                + "</style>";

        SinkEventTestingSink sink = new SinkEventTestingSink();

        parser.setValidate(false);
        parser.parse(text, sink);

        Iterator<SinkEventElement> it = sink.getEventList().iterator();
        SinkEventElement styleElm = it.next();
        assertEquals("unknown", styleElm.getName());
        assertEquals("style", styleElm.getArgs()[0]);
        assertEquals("markupLineBreak", it.next().getName());
        SinkEventElement cdataElm = it.next();
        assertEquals("unknown", cdataElm.getName());
        assertEquals("CDATA", cdataElm.getArgs()[0]);
        SinkEventElement styleElm2 = it.next();
        assertEquals("unknown", styleElm2.getName());
        assertEquals("style", styleElm2.getArgs()[0]);
        assertFalse(it.hasNext());
    }

    @Test
    void listItemsInUnorderedListNestedInOrderedList() throws Exception {
        assertEventNames(
                "<ol><li>one<ul><li>a</li></ul></li><li>two</li></ol>",
                "numberedList",
                "numberedListItem",
                "text",
                "list",
                "listItem",
                "text",
                "listItem_",
                "list_",
                "numberedListItem_",
                "numberedListItem",
                "text",
                "numberedListItem_",
                "numberedList_");
    }

    @Test
    void listItemsInOrderedListNestedInUnorderedList() throws Exception {
        assertEventNames(
                "<ul><li>x<ol><li>y</li></ol></li><li>z</li></ul>",
                "list",
                "listItem",
                "text",
                "numberedList",
                "numberedListItem",
                "text",
                "numberedListItem_",
                "numberedList_",
                "listItem_",
                "listItem",
                "text",
                "listItem_",
                "list_");
    }

    private void assertEventNames(String text, String... expected) throws Exception {
        SinkEventTestingSink sink = new SinkEventTestingSink();

        parser.parse(text, sink);

        Iterator<SinkEventElement> it = sink.getEventList().iterator();
        for (String name : expected) {
            assertEquals(name, it.next().getName());
        }
        assertFalse(it.hasNext());
    }

    @Override
    protected String getVerbatimSource() {
        return "<pre><![CDATA[<>{}=#*]]></pre>";
    }

    @Override
    protected String getVerbatimCodeSource() {
        return "<source><![CDATA[<>{}=#*]]></source>";
    }

    /**
     * As XDoc 2 is based on XHTML 1.0 Transitional is must support even attributes obsolete in XHTML5
     * @throws ParseException
     */
    @Test
    void xhtml1AttributesObsoleteInXhtml5() throws Exception {
        final String text = "<a name=\"test\"></a>";

        SinkEventTestingSink sink = new SinkEventTestingSink();

        parser.setValidate(false);
        parser.parse(text, sink);
        Iterator<SinkEventElement> it = sink.getEventList().iterator();
        SinkEventAttributeSet anchorAttributes = new SinkEventAttributeSet();
        anchorAttributes.addAttribute("id", "test");
        assertSinkEquals(it.next(), "anchor", "test", anchorAttributes);
        assertSinkEquals(it, "anchor_");

        sink.reset();
        parser.parse("<table class=\"myclass\" border=\"1\" align=\"center\" style=\"color:blue;\"></table>", sink);
        it = sink.getEventList().iterator();
        SinkEventElement tableElement = it.next();
        assertSinkAttributeEquals(tableElement, "table", "style", "text-align: center; color:blue;");
        assertSinkAttributeEquals(tableElement, "table", "class", "bodyTableBorder myclass");
        assertSinkEquals(it, "tableRows", "tableRows_", "table_");
    }

    /**
     * As XDoc 2 is based on XHTML 1.0 Transitional is must support even elements obsolete in XHTML5
     * @throws ParseException
     */
    @Test
    void xhtml1ElementsObsoleteInXhtml5() throws Exception {
        final String text = "<tt>test</tt>";

        SinkEventTestingSink sink = new SinkEventTestingSink();

        parser.setValidate(false);
        parser.parse(text, sink);
        Iterator<SinkEventElement> it = sink.getEventList().iterator();
        SinkEventAttributeSet anchorAttributes = new SinkEventAttributeSet();
        anchorAttributes.addAttribute("id", "test");
        assertSinkEquals(it.next(), "inline", SinkEventAttributeSet.Semantics.CODE);
        assertSinkEquals(it.next(), "text", "test", null);
        assertSinkEquals(it, "inline_");

        sink.reset();
        parser.parse("<strike>test</strike>", sink);
        it = sink.getEventList().iterator();
        assertSinkEquals(it.next(), "inline", SinkEventAttributeSet.Semantics.DELETE);
        assertSinkEquals(it.next(), "text", "test", null);
        assertSinkEquals(it, "inline_");
    }

    @Test
    void indentedTags() throws Exception {
        final String text = "<section name=\"test\">\n" + "    <p>test</p>\n" + "</section>";

        SinkEventTestingSink sink = new SinkEventTestingSink();

        parser.setValidate(false);
        parser.parse(text, sink);
        Iterator<SinkEventElement> it = sink.getEventList().iterator();
        assertSinkEquals(
                it,
                "section1",
                "sectionTitle1",
                "text",
                "sectionTitle1_",
                "markupLineBreak",
                "paragraph",
                "text",
                "paragraph_",
                "markupLineBreak",
                "section1_");
    }
}
