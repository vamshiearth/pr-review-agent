
package com.vamshi.pragent;
import com.vamshi.pragent.diff.DiffParser; import org.junit.jupiter.api.Test; import static org.junit.jupiter.api.Assertions.*;
class DiffParserTest {
  String diff = "diff --git a/src/A.java b/src/A.java\n--- a/src/A.java\n+++ b/src/A.java\n@@ -1,3 +1,4 @@\n class A {\n+  String password = \"hunter2\";\n   int x;\n-  int y;\n+  void m() {}\n }\n";
  @Test void mapsAddedLinesToNewLineNumbers(){ var files=new DiffParser().parse(diff);
    assertEquals(1, files.size()); assertEquals("src/A.java", files.get(0).path());
    assertEquals(2, files.get(0).addedLines().size());
    assertEquals(2, files.get(0).addedLines().get(0).newLine());
    assertEquals(4, files.get(0).addedLines().get(1).newLine()); }
  @Test void skipsLockAndBinaryFiles(){ var p=new DiffParser();
    assertFalse(p.isReviewable("package-lock.json")); assertFalse(p.isReviewable("app.min.js")); assertFalse(p.isReviewable("logo.png"));
    assertTrue(p.isReviewable("src/Main.java")); }
  @Test void emptyDiffParsesToNothing(){ assertTrue(new DiffParser().parse("").isEmpty()); }
}
