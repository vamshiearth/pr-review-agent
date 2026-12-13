
package com.vamshi.pragent;
import com.vamshi.pragent.rules.PrAgentConfig; import org.junit.jupiter.api.Test; import static org.junit.jupiter.api.Assertions.*;
class PrAgentConfigTest {
  @Test void parsesYamlAndGlobs(){ var c=PrAgentConfig.parse("ignored_paths:\n  - \"docs/**\"\n  - \"**/generated/**\"\nmin_severity: WARNING\n");
    assertTrue(c.isIgnored("docs/readme.md")); assertTrue(c.isIgnored("src/generated/Foo.java")); assertFalse(c.isIgnored("src/Main.java"));
    assertTrue(c.belowMin(com.vamshi.pragent.domain.Enums.Severity.NIT)); assertFalse(c.belowMin(com.vamshi.pragent.domain.Enums.Severity.BLOCKER)); }
  @Test void blankYamlGivesDefaults(){ assertEquals("NIT", PrAgentConfig.parse("").minSeverity()); assertEquals("NIT", PrAgentConfig.parse(null).minSeverity()); }
  @Test void chunkingSplitsEvenly(){ var parts=com.vamshi.pragent.indexing.RepoIndexer.chunk("abcdefghij", 4);
    assertEquals(3, parts.size()); assertEquals("abcd", parts.get(0)); assertEquals("ij", parts.get(2)); }
}
