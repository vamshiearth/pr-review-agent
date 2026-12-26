package com.vamshi.pragent.rules;

import com.vamshi.pragent.domain.Enums.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class PrAgentConfigTest {
  @Test void readsEverySetting() {
    var config = PrAgentConfig.parse("""
        ignored_paths: ["docs/**"]
        severity_overrides: { security: blocker }
        disabled_checks: [style, "n plus one"]
        min_severity: Warning
        guidelines:
          - Money is always BigDecimal
        learn_from_repo: true
        """);
    assertTrue(config.problems().isEmpty(), config.problems().toString());
    assertTrue(config.isIgnored("docs/readme.md"));
    assertEquals(Severity.BLOCKER, config.applyOverride(Category.SECURITY, Severity.NIT));
    assertTrue(config.isDisabled(Category.STYLE) && config.isDisabled(Category.N_PLUS_ONE));
    assertTrue(config.belowMin(Severity.NIT) && !config.belowMin(Severity.WARNING));
    assertEquals("Money is always BigDecimal", config.guidelines().getFirst());
    assertTrue(config.learnFromRepo());
  }

  @Test void mistakesAreNamedAndTheRestIsUsed() {
    var config = PrAgentConfig.parse("ignore_paths: [docs]\nmin_severity: WARN\ndisabled_checks: [speed, STYLE]\n");
    assertEquals(java.util.List.of("There is no setting called ignore_paths. Did you mean ignored_paths?",
        "There is no check called speed", "There is no severity called WARN"), config.problems());
    assertTrue(config.isDisabled(Category.STYLE));
    assertEquals(java.util.List.of("The file is not valid YAML, see line 2"), PrAgentConfig.parse("a: [b\n  - c: [").problems());
  }

  @ParameterizedTest
  @CsvSource({"docs/**,docs/a/b.md,true", "**/generated/**,generated/X.java,true", "**/generated/**,src/generated/X.java,true",
      "*.md,docs/a.md,false", "**/*.md,a.md,true", "src/(old)/*,src/(old)/A.java,true", "docs/,docs/x/y,true", "a?.java,a1.java,true"})
  void globs(String glob, String path, boolean ignored) { assertEquals(ignored, PrAgentConfig.matches(glob, path)); }
}
