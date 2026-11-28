package org.pflavio.chesstactics;

import org.junit.Test;
import static org.junit.Assert.*;

public class SiteTest {
    private static final String URL=Site.HOME+"one/two/three/1_2_3_2.html";
    @Test public void shareKeepsPositionAndRequiresTheSourceHost() {
        assertEquals(URL,Site.fromShared("Read this: http://chesstactics.org/one/two/three/1_2_3_2.html?ref=share#diagram"));
        assertEquals("",Site.lesson("https://www.chesstactics.org.example/1_2_3_2.html"));
        assertEquals("",Site.lesson("https://name@www.chesstactics.org/1_2_3_2.html"));
        assertEquals("1.2.3",Site.topic(URL));
    }
    @Test public void everyArchivedLessonRendersWithItsOwnFigures() throws Exception {
        java.io.File[] archives=new java.io.File(System.getProperty("bookDirectory")).listFiles(f->f.getName().endsWith(".zip"));
        assertNotNull(archives);
        int total=0;
        for(java.io.File archive:archives) {
            try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(archive)) {
                java.util.Enumeration<? extends java.util.zip.ZipEntry> all=zip.entries();
                while(all.hasMoreElements()) {
                    java.util.zip.ZipEntry entry=all.nextElement();
                    if(!entry.getName().endsWith(".html")) continue;
                    String id=entry.getName().replace("pages/","").replace(".html","");
                    String url=Site.HOME+"part/chapter/topic/"+id.replace('.','_')+".html";
                    String raw=new String(zip.getInputStream(entry).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                    Site.Page p=Site.parse(url,raw);
                    assertFalse(id,p.html.isEmpty());
                    assertEquals(id,Integer.parseInt(id.substring(id.lastIndexOf('.')+1)),p.number);
                    for(String image:p.images) assertNotNull(id+" "+image,zip.getEntry("figures/"+Library.fileName(image)));
                    total++;
                }
            }
        }
        assertEquals(1175,total);
    }
    @Test public void originalFigureAndLabelsSurviveButActiveContentIsDropped() throws Exception {
        String image="<div class='tactics figure'><img src='/gfx/figures/test.svg'><span class='to-move'>Black to move</span></div>";
        String prose="<div class='tactics text'><div class=header><h3>A topic</h3></div><p onclick='x()'>Example <i>line</i>.</p><script>track()</script></div>";
        String nav="<div class=navigation><a class=previous href='1_2_3_1.html'>Prev</a><span>2 of 3</span><a class=next href='1_2_3_3.html'>Next</a></div>";
        Site.Page p=Site.parse(URL,image+image+prose+nav);
        assertEquals(1,p.images.size()); assertEquals("Black to move",p.caption);
        assertTrue(p.html.contains("<i>line</i>")); assertFalse(p.html.contains("onclick")); assertFalse(p.html.contains("track()"));
        assertEquals(3,p.total); assertEquals("1.2.3.3",Site.id(p.next));
    }
    @Test(expected=java.io.IOException.class) public void rejectsNonLessonResponses() throws Exception {
        Site.parse(URL,"<html><p>File not found</p></html>");
    }
}
