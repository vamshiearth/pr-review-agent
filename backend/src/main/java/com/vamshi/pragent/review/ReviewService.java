
package com.vamshi.pragent.review;
import com.vamshi.pragent.config.AppProperties; import com.vamshi.pragent.diff.DiffParser;
import com.vamshi.pragent.domain.*; import com.vamshi.pragent.github.GitHubClient;
import com.vamshi.pragent.indexing.PatternRetriever; import com.vamshi.pragent.llm.LlmAdapter;
import com.vamshi.pragent.repo.*; import com.vamshi.pragent.rules.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async; import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant; import java.util.*; import java.util.concurrent.*;
/** Async review pipeline: diff -> filter/config -> per-file engine (LLM if a
 *  key is configured, otherwise the honest RULES fallback) -> store findings
 *  -> post ONE GitHub review with inline comments + risk-scored summary. */
@Service public class ReviewService {
  private final ReviewJobRepository jobs; private final FindingRepository findings; private final GitHubClient gh;
  private final DiffParser diff; private final RulesEngine rules; private final LlmAdapter llm;
  private final PatternRetriever patterns; private final RiskScorer scorer; private final AppProperties props;
  private final Executor fileExecutor;
  public ReviewService(ReviewJobRepository j, FindingRepository f, GitHubClient g, DiffParser d, RulesEngine r,
                       LlmAdapter l, PatternRetriever p, RiskScorer s, AppProperties props,
                       @Qualifier("fileExecutor") Executor fileExecutor){
    jobs=j; findings=f; gh=g; diff=d; rules=r; llm=l; patterns=p; scorer=s; this.props=props;
    this.fileExecutor=fileExecutor; }

  /** Outcome of analysing one file: the post-processed drafts plus whether
   *  the LLM (not the rules fallback) produced them. */
  record FileOutcome(List<FindingDraft> drafts, boolean llmAnswered) {}

  /** Per-file pipeline, identical semantics to the old sequential loop:
   *  pattern context, LLM with per-file rules fallback (or rules directly),
   *  then min-severity filter / severity overrides / pattern citation.
   *  Runs on fileExecutor threads: touches no JPA entity state — the repo is
   *  only read for its id by the chunk repository, and everything else is
   *  plain values — so it is safe off the review transaction thread. */
  FileOutcome reviewOneFile(RepositoryRecord repo, String repoFullName, DiffParser.FileDiff file,
                            PrAgentConfig cfg, boolean useLlm){
    String ctx; try{ ctx=patterns.contextFor(repo, file.path()); }
    catch(Exception e){ ctx="(pattern context unavailable)"; }
    List<FindingDraft> drafts; boolean answered=false;
    if(useLlm){
      try{ drafts=llm.reviewFile(repoFullName, file, ctx); answered=true; }
      catch(Exception e){
        // One bad file (or a Gemini quota/5xx blip) must not sink the whole
        // review: fall back to the deterministic rules engine for this file.
        try{ drafts=rules.reviewFile(file, cfg); }
        catch(Exception e2){ drafts=List.of(); } }
    } else {
      try{ drafts=rules.reviewFile(file, cfg); }
      catch(Exception e){ drafts=List.of(); } }
    List<FindingDraft> out=new ArrayList<>();
    for(var d: drafts){ if(cfg.belowMin(d.severity())) continue;
      out.add(new FindingDraft(d.filePath(), d.line(), cfg.applyOverride(d.category(), d.severity()), d.category(), d.message(), d.suggestedFix(),
        ctx.startsWith("(")? d.patternReference() : "Pattern context retrieved from "+repoFullName+" indexed files")); }
    return new FileOutcome(out, answered); }

  @Async("reviewExecutor") @Transactional public void runReview(Long jobId){
    ReviewJob job=jobs.findById(jobId).orElseThrow();
    job.status=Enums.JobStatus.RUNNING; job.startedAt=Instant.now();
    boolean useLlm=llm.isConfigured(); job.scoringMode= useLlm? Enums.ScoringMode.LLM : Enums.ScoringMode.RULES; jobs.save(job);
    try{
      var pr=job.pullRequest; var repo=pr.repository; long inst=repo.installation.githubInstallationId;
      String cfgText=gh.fetchFileContent(inst, repo.fullName, ".pr-agent.yaml", pr.baseBranch==null?"main":pr.baseBranch);
      PrAgentConfig cfg=PrAgentConfig.parse(cfgText);
      String rawDiff=gh.fetchDiff(inst, repo.fullName, pr.githubPrNumber);
      var files=diff.parse(rawDiff).stream().filter(f->diff.isReviewable(f.path())).filter(f->!cfg.isIgnored(f.path()))
        .limit(props.review().maxFiles()).toList();
      List<FindingDraft> all=new ArrayList<>();
      // Per-file analysis fans out on fileExecutor (bounded): the baseline
      // benchmark showed the old sequential loop cost the SUM of per-file
      // LLM latencies (~25 s x files). Futures are joined in file order, so
      // findings keep diff order exactly as the sequential loop produced.
      List<CompletableFuture<FileOutcome>> pending=new ArrayList<>();
      for(var file: files)
        pending.add(CompletableFuture.supplyAsync(()->reviewOneFile(repo, repo.fullName, file, cfg, useLlm), fileExecutor));
      boolean llmUsed=false; // did the LLM actually review at least one file?
      for(var fut: pending){ FileOutcome o=fut.join(); if(o.llmAnswered()) llmUsed=true; all.addAll(o.drafts()); }
      for(var d: all){ var f=new Finding(); f.reviewJob=job; f.filePath=d.filePath(); f.line=d.line(); f.severity=d.severity();
        f.category=d.category(); f.message=d.message(); f.suggestedFix=d.suggestedFix(); f.patternReference=d.patternReference(); findings.save(f); }
      int risk=scorer.score(all); job.riskScore=risk;
      // Inline comments: only findings anchored to an added line can be posted inline.
      Set<String> addedKeys=new HashSet<>(); files.forEach(fl->fl.addedLines().forEach(al->addedKeys.add(fl.path()+":"+al.newLine())));
      List<Map<String,Object>> comments=new ArrayList<>();
      for(var d: all){ if(d.line()==null||!addedKeys.contains(d.filePath()+":"+d.line())) continue;
        String body="**["+d.severity()+"] "+d.category()+"** — "+d.message();
        if(d.suggestedFix()!=null&&!d.suggestedFix().isBlank()) body+="\n\n```suggestion\n"+d.suggestedFix()+"\n```";
        comments.add(Map.of("path",d.filePath(),"line",d.line(),"side","RIGHT","body",body)); }
      // Honest labelling: if the LLM failed on every file, this review was
      // produced by the rules engine and must be labelled RULES, not LLM.
      boolean effectiveLlm= useLlm && llmUsed;
      if(useLlm && !llmUsed) job.scoringMode=Enums.ScoringMode.RULES;
      String summary=summary(job, all, risk, effectiveLlm);
      job.githubReviewId=gh.postReview(inst, repo.fullName, pr.githubPrNumber, pr.headSha, summary, comments);
      job.status=Enums.JobStatus.DONE;
    }catch(Exception e){ job.status=Enums.JobStatus.FAILED; job.errorMessage=e.getClass().getSimpleName()+": "+e.getMessage(); }
    job.finishedAt=Instant.now(); jobs.save(job); }

  String summary(ReviewJob job, List<FindingDraft> all, int risk, boolean useLlm){
    long b=all.stream().filter(f->f.severity()==Enums.Severity.BLOCKER).count();
    long wn=all.stream().filter(f->f.severity()==Enums.Severity.WARNING).count();
    long n=all.stream().filter(f->f.severity()==Enums.Severity.NIT).count();
    return "## PR Review Agent\n\n**Risk score: "+risk+"/100 ("+scorer.label(risk)+")** · Blockers: "+b+" · Warnings: "+wn+" · Nits: "+n
      +"\n\nScoring mode: **"+(useLlm?"LLM":"RULES — deterministic static checks only (no LLM key configured; not an AI review)")+"**"
      +"\n\nFindings are advisory and do not replace human review."; }
}
