package com.vamshi.pragent;
import com.vamshi.pragent.diff.DiffParser; import com.vamshi.pragent.domain.Enums;
import com.vamshi.pragent.rules.PrAgentConfig;
import org.junit.jupiter.api.Test; import static org.junit.jupiter.api.Assertions.*;
/** Regression tests for the Dec 15, 2026 outsider-use audit fixes:
 *  a stranger's malformed .pr-agent.yaml, deleted/binary files in a PR,
 *  and oversized file patches must never silently kill or corrupt a review. */
class OutsiderRobustnessTest {

  // --- Fix A: config parsing can never throw ---
  @Test void malformedYamlFallsBackToDefaults(){
    var c=PrAgentConfig.parse("ignored_paths: [unclosed\n  - broken: [");
    assertEquals(Enums.Severity.NIT, c.minSeverity());
    assertFalse(c.isIgnored("docs/readme.md")); }
  @Test void nonMapYamlFallsBackToDefaults(){
    assertEquals(Enums.Severity.NIT, PrAgentConfig.parse("- just\n- a\n- list").minSeverity());
    assertEquals(Enums.Severity.NIT, PrAgentConfig.parse("42").minSeverity()); }
  @Test void invalidMinSeverityIsNormalizedNotFatal(){
    var c=PrAgentConfig.parse("min_severity: WARN\n"); // not a real severity name
    assertEquals(Enums.Severity.NIT, c.minSeverity());
    assertFalse(c.belowMin(Enums.Severity.NIT));
    assertFalse(c.belowMin(Enums.Severity.BLOCKER)); }
  @Test void validMinSeverityStillFilters(){
    var c=PrAgentConfig.parse("min_severity: warning\n");
    assertEquals(Enums.Severity.WARNING, c.minSeverity());
    assertTrue(c.belowMin(Enums.Severity.NIT));
    assertFalse(c.belowMin(Enums.Severity.WARNING)); }

  // --- Fix D: deleted / binary sections cannot pollute the previous file ---
  @Test void deletedFileSectionDoesNotBleedIntoPreviousFile(){
    String diff=String.join("\n",
      "diff --git a/src/A.java b/src/A.java",
      "--- a/src/A.java","+++ b/src/A.java",
      "@@ -1,1 +1,2 @@"," class A {","+  int added;"," }",
      "diff --git a/src/Gone.java b/src/Gone.java",
      "deleted file mode 100644",
      "--- a/src/Gone.java","+++ /dev/null",
      "@@ -1,2 +0,0 @@","-class Gone {","-}");
    var files=new DiffParser().parse(diff);
    assertEquals(1, files.size());
    assertEquals("src/A.java", files.get(0).path());
    assertEquals(1, files.get(0).addedLines().size());
    assertFalse(files.get(0).patch().contains("Gone")); }
  @Test void binarySectionDoesNotBleedIntoPreviousFile(){
    String diff=String.join("\n",
      "diff --git a/src/A.java b/src/A.java",
      "--- a/src/A.java","+++ b/src/A.java",
      "@@ -1,1 +1,2 @@"," class A {","+  int added;"," }",
      "diff --git a/logo.png b/logo.png",
      "new file mode 100644",
      "Binary files /dev/null and b/logo.png differ",
      "diff --git a/src/B.java b/src/B.java",
      "--- a/src/B.java","+++ b/src/B.java",
      "@@ -1,1 +1,2 @@"," class B {","+  String password = \"hunter2\";"," }");
    var files=new DiffParser().parse(diff);
    assertEquals(2, files.size());
    assertEquals("src/B.java", files.get(1).path());
    assertFalse(files.get(0).patch().contains("Binary")); }
}
