package com.vamshi.pragent.rules;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vamshi.pragent.diff.DiffParser.FileDiff;
import com.vamshi.pragent.domain.Enums.*;
import org.junit.jupiter.api.*;

import java.util.*;
import java.util.stream.*;

import static org.junit.jupiter.api.Assertions.*;

class RulesEngineTest {
  private final RulesEngine rules = new RulesEngine();

  /** The website has to give the same answers: frontend/test/checks.test.mjs reads the same file. */
  @TestFactory Stream<DynamicTest> sharedCases() throws Exception {
    JsonNode cases = new ObjectMapper().readTree(getClass().getResource("/checks.json"));
    return StreamSupport.stream(cases.spliterator(), false).map(item -> DynamicTest.dynamicTest(item.get("name").asText(), () -> {
      var expected = StreamSupport.stream(item.get("found").spliterator(), false)
          .map(f -> f.get("line").asInt() + " " + f.get("severity").asText() + " " + f.get("category").asText()
              + (f.has("fix") ? " " + f.get("fix").asText() : "")).toList();
      var found = rules.reviewFile(FileDiff.of(item.get("path").asText(), item.get("patch").asText()), PrAgentConfig.defaults()).stream()
          .map(f -> f.line() + " " + f.severity() + " " + f.category() + (f.suggestedFix() == null ? "" : " " + f.suggestedFix())).toList();
      assertEquals(expected, found);
    }));
  }

  private static FileDiff file(String path, int lines) {
    return FileDiff.of(path, "@@ -0,0 +1," + lines + " @@\n" + "+int a;\n".repeat(lines));
  }

  @Test void missingTestsAreOneRemarkAboutTheWholeChange() {
    var remarks = rules.reviewChange(List.of(file("src/A.java", 6), file("src/B.java", 30)), PrAgentConfig.defaults());
    assertEquals(1, remarks.size());
    assertEquals("src/B.java", remarks.getFirst().filePath());
    assertTrue(remarks.getFirst().message().startsWith("36 lines"));
    assertTrue(rules.reviewChange(List.of(file("src/A.java", 30), file("src/test/java/ATest.java", 1)), PrAgentConfig.defaults()).isEmpty());
    assertTrue(rules.reviewChange(List.of(file("src/A.java", 3)), PrAgentConfig.defaults()).isEmpty());
    assertTrue(rules.reviewChange(List.of(file("README.md", 90)), PrAgentConfig.defaults()).isEmpty());
  }

  @Test void houseRulesChangeAndHideFindings() {
    var secret = FileDiff.of("src/A.java", "@@ -0,0 +1,2 @@\n+String password = \"hunter2secret\";\n+System.out.println(1);");
    assertEquals(List.of(Category.STYLE), rules.reviewFile(secret, PrAgentConfig.parse("disabled_checks: [security]")).stream().map(f -> f.category()).toList());
    assertEquals(List.of(Severity.NIT, Severity.NIT), rules.reviewFile(secret, PrAgentConfig.parse("severity_overrides: {SECURITY: nit}")).stream().map(f -> f.severity()).toList());
    assertEquals(1, rules.reviewFile(secret, PrAgentConfig.parse("min_severity: warning")).size());
  }
}
