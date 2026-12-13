
package com.vamshi.pragent;
import com.vamshi.pragent.diff.DiffParser; import com.vamshi.pragent.domain.Enums;
import com.vamshi.pragent.rules.*; import org.junit.jupiter.api.Test; import java.util.List; import static org.junit.jupiter.api.Assertions.*;
class RulesEngineTest {
  DiffParser.FileDiff file(String path, String... lines){ java.util.List<DiffParser.DiffLine> ls=new java.util.ArrayList<>();
    for(int i=0;i<lines.length;i++) ls.add(new DiffParser.DiffLine(i+1, lines[i]));
    return new DiffParser.FileDiff(path, ls, String.join("\n", lines)); }
  @Test void flagsHardcodedSecretAsBlocker(){ var out=new RulesEngine().reviewFile(
      file("src/A.java","String password = \"hunter2secret\";"), PrAgentConfig.defaults());
    assertTrue(out.stream().anyMatch(f->f.severity()==Enums.Severity.BLOCKER && f.category()==Enums.Category.SECURITY)); }
  @Test void flagsLoopRepositoryCallAsNPlusOne(){ var out=new RulesEngine().reviewFile(
      file("src/S.java","for (var id : ids) {","repo.findById(id);","}"), PrAgentConfig.defaults());
    assertTrue(out.stream().anyMatch(f->f.category()==Enums.Category.N_PLUS_ONE)); }
  @Test void configCanIgnoreAndDisable(){ var cfg=PrAgentConfig.parse("disabled_checks: [SECURITY]\n");
    var out=new RulesEngine().reviewFile(file("src/A.java","String password = \"hunter2secret\";"), cfg);
    assertTrue(out.stream().noneMatch(f->f.category()==Enums.Category.SECURITY)); }
  @Test void riskScorerWeightsBlockersMost(){ var drafts=List.of(
      new com.vamshi.pragent.review.FindingDraft("a",1,Enums.Severity.BLOCKER,Enums.Category.SECURITY,"x",null,null),
      new com.vamshi.pragent.review.FindingDraft("a",2,Enums.Severity.NIT,Enums.Category.STYLE,"y",null,null));
    assertEquals(28, new com.vamshi.pragent.review.RiskScorer().score(drafts)); }
}
