
package com.vamshi.pragent.rules;
import com.vamshi.pragent.diff.DiffParser; import com.vamshi.pragent.domain.Enums.*;
import com.vamshi.pragent.review.FindingDraft; import org.springframework.stereotype.Component; import java.util.*; import java.util.regex.*;
/** Deterministic fallback engine used when no LLM_API_KEY is configured.
 *  Results from this engine are ALWAYS labelled scoring_mode=RULES in the DB,
 *  the PR summary and the dashboard — never presented as AI review. */
@Component public class RulesEngine {
  private static final Pattern SECRET=Pattern.compile("(?i)(password|secret|api[_-]?key|token)\\s*=\\s*\"[^\"]{4,}\"");
  private static final Pattern SQL_CONCAT=Pattern.compile("(?i)(select|insert|update|delete).*\\+\\s*\\w|createQuery\\(\"[^\"]*\"\\s*\\+");
  private static final Pattern LOOP_CALL=Pattern.compile("\\.(find|get|query|load|fetch)[A-Z]\\w*\\(");
  public List<FindingDraft> reviewFile(DiffParser.FileDiff file, PrAgentConfig cfg){
    List<FindingDraft> out=new ArrayList<>(); boolean inLoop=false;
    boolean touchesCode=file.addedLines().stream().anyMatch(l->l.content().contains("class ")||l.content().contains("void ")||l.content().contains("public "));
    for(var l: file.addedLines()){ String c=l.content(); String t=c.trim();
      if(t.startsWith("for ")||t.startsWith("for(")||t.contains(".forEach(")||t.startsWith("while")) inLoop=true;
      if(t.equals("}")) inLoop=false;
      if(!cfg.isDisabled(Category.SECURITY) && SECRET.matcher(c).find())
        add(out,cfg,file,l,Severity.BLOCKER,Category.SECURITY,"Possible hard-coded secret. Move it to environment/secret storage and rotate it if it was ever real.",null);
      if(!cfg.isDisabled(Category.SECURITY) && SQL_CONCAT.matcher(c).find())
        add(out,cfg,file,l,Severity.BLOCKER,Category.SECURITY,"SQL appears to be built by string concatenation — injection risk. Use bound parameters / a parameterized query.",null);
      if(!cfg.isDisabled(Category.CORRECTNESS) && t.matches("catch\\s*\\([^)]*\\)\\s*\\{\\s*\\}"))
        add(out,cfg,file,l,Severity.WARNING,Category.CORRECTNESS,"Empty catch block swallows failures. Log or handle the exception.",null);
      if(!cfg.isDisabled(Category.CORRECTNESS) && (c.contains("System.out.println")||c.contains("printStackTrace()")))
        add(out,cfg,file,l,Severity.NIT,Category.STYLE,"Debug output left in code (System.out / printStackTrace). Use the logger.",null);
      if(!cfg.isDisabled(Category.NULL_SAFETY) && c.matches(".*=\\s*.*\\.get\\(\\)\\s*;") && !c.contains("orElse"))
        add(out,cfg,file,l,Severity.WARNING,Category.NULL_SAFETY,"Optional.get() without a presence check can throw NoSuchElementException. Prefer orElseThrow / orElse.",null);
      if(!cfg.isDisabled(Category.N_PLUS_ONE) && inLoop && LOOP_CALL.matcher(c).find())
        add(out,cfg,file,l,Severity.WARNING,Category.N_PLUS_ONE,"Repository/lookup call inside a loop — possible N+1. Batch-fetch before the loop or use a join fetch.",null);
      if(!cfg.isDisabled(Category.TRANSACTION) && (c.contains(".save(")||c.contains(".delete(")) && file.path().endsWith("Controller.java"))
        add(out,cfg,file,l,Severity.WARNING,Category.TRANSACTION,"Persistence call in a controller. Move writes into a @Transactional service method so multi-step changes are atomic.",null);
    }
    if(!cfg.isDisabled(Category.MISSING_TEST) && touchesCode && !file.path().contains("Test"))
      out.add(new FindingDraft(file.path(), null, cfg.applyOverride(Category.MISSING_TEST,Severity.NIT), Category.MISSING_TEST,
        "This change adds/modifies production code; no test change was detected in the same file set. Confirm test coverage for the new behaviour.", null, null));
    return out; }
  private void add(List<FindingDraft> out, PrAgentConfig cfg, DiffParser.FileDiff f, DiffParser.DiffLine l,
                   Severity s, Category cat, String msg, String fix){
    Severity sev=cfg.applyOverride(cat,s); if(cfg.belowMin(sev)) return;
    out.add(new FindingDraft(f.path(), l.newLine(), sev, cat, msg, fix, null)); }
}
