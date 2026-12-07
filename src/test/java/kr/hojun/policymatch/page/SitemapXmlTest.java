package kr.hojun.policymatch.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * sitemap.xml 본문 모양: 홈이 첫 줄 · 정책마다 loc · lastmod · XML 로 읽힘. (D-037)
 */
class SitemapXmlTest {

    static final String BASE = "https://chajaga.com";

    @Test
    void 홈이_첫_줄이고_정책마다_주소와_바뀐_날을_적는다() throws Exception {
        String xml = SitemapXml.of(BASE, List.of(
                new SitemapEntry(131615, "kstartup", null, LocalDate.of(2026, 12, 5)),
                new SitemapEntry(132024, "alio", LocalDate.of(2099, 1, 31), null)));

        Document doc = parse(xml);
        assertEquals(SitemapXml.NAMESPACE, doc.getDocumentElement().getNamespaceURI());
        assertEquals("urlset", doc.getDocumentElement().getLocalName());

        NodeList locs = doc.getElementsByTagNameNS(SitemapXml.NAMESPACE, "loc");
        assertEquals(3, locs.getLength());
        assertEquals("https://chajaga.com/", locs.item(0).getTextContent());
        assertEquals("https://chajaga.com/p/131615", locs.item(1).getTextContent());
        assertEquals("https://chajaga.com/p/132024", locs.item(2).getTextContent());

        // lastmod 는 날짜를 아는 정책에만 (홈 · updated_at 없는 정책은 생략)
        NodeList lastmods = doc.getElementsByTagNameNS(SitemapXml.NAMESPACE, "lastmod");
        assertEquals(1, lastmods.getLength());
        assertEquals("2026-12-05", lastmods.item(0).getTextContent());
    }

    @Test
    void 후보가_없어도_홈_한_줄짜리_올바른_XML이다() throws Exception {
        String xml = SitemapXml.of(BASE, List.of());

        assertTrue(xml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"));
        Document doc = parse(xml);
        assertEquals(1, doc.getElementsByTagNameNS(SitemapXml.NAMESPACE, "url").getLength());
    }

    static Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }
}
