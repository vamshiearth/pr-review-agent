package com.vamshi.pragent;

import com.vamshi.pragent.diff.DiffParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiffParserTest {
  private final DiffParser parser = new DiffParser();

  @Test void addedLinesGetTheirNumberInTheNewVersion() {
    var file = parser.parse("""
        diff --git a/src/A.java b/src/A.java
        --- a/src/A.java
        +++ b/src/A.java
        @@ -1,3 +1,4 @@
         class A {
        +  String password = "hunter2";
           int x;
        -  int y;
        +  void m() {}
         }
        """).getFirst();
    assertEquals("src/A.java", file.path());
    assertEquals(List.of(2, 4), file.addedLines().stream().map(DiffParser.DiffLine::newLine).toList());
    assertEquals(5, file.newSide().size());
  }

  @Test void aLineThatLooksLikeAHeaderStaysALine() {
    var files = parser.parse("diff --git a/x b/x\n--- a/x\n+++ b/x\n@@ -1 +1,2 @@\n+++ b/other\n a\n");
    assertEquals(1, files.size());
    assertEquals("++ b/other", files.getFirst().addedLines().getFirst().content());
  }

  @Test void namesWithSpecialLettersAreRead() {
    assertEquals("café.java", parser.parse("diff --git \"a/caf\\303\\251.java\" \"b/caf\\303\\251.java\"\n+++ \"b/caf\\303\\251.java\"\n@@ -0,0 +1 @@\n+a\n").getFirst().path());
  }

  @Test void lockFilesPicturesAndGeneratedCodeAreSkipped() {
    for (String path : List.of("package-lock.json", "web/pnpm-lock.yaml", "app.min.js", "logo.png", "icon.svg", "src/generated/A.java", "Cargo.lock"))
      assertFalse(parser.isReviewable(path), path);
    for (String path : List.of("src/Main.java", "docs/vendors.md", "map.ts")) assertTrue(parser.isReviewable(path), path);
  }

  @Test void nothingIsNothing() { assertTrue(parser.parse("").isEmpty()); }
}
