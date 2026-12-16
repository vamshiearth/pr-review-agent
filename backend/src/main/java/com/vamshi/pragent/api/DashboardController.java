package com.vamshi.pragent.api;
import com.vamshi.pragent.domain.*; import com.vamshi.pragent.repo.*;
import org.springframework.http.HttpStatus; import org.springframework.web.bind.annotation.*; import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
/** Read API for the React dashboard. Every data endpoint is scoped by
 *  DashboardScope: a signed-in (GitHub OAuth) caller sees only their own
 *  installations' data; an anonymous caller sees only the app owner's
 *  installations (the public portfolio demo set). No endpoint returns
 *  another installation's repos, PR titles, findings or aggregates. */
@RestController @RequestMapping("/api") @CrossOrigin(origins="*") @Transactional(readOnly=true)
public class DashboardController {
  private final InstallationRepository installations; private final RepositoryRecordRepository repositories;
  private final ReviewJobRepository jobs; private final FindingRepository findings;
  private final DashboardScope scope;
  public DashboardController(InstallationRepository i, RepositoryRecordRepository r, ReviewJobRepository j, FindingRepository f, DashboardScope s){
    installations=i; repositories=r; jobs=j; findings=f; scope=s; }
  public record FindingDto(Long id,String filePath,Integer line,String severity,String category,String message,String suggestedFix,String patternReference){}
  public record ReviewDto(Long id,String repo,String prTitle,int prNumber,String status,String scoringMode,Integer riskScore,
                          String errorMessage,List<FindingDto> findings,ReviewTrace.Coverage coverage,ReviewTrace trace){}
  private FindingDto toDto(Finding f){ return new FindingDto(f.id,f.filePath,f.line,f.severity.name(),f.category.name(),f.message,f.suggestedFix,f.patternReference); }
  private ReviewDto toDto(ReviewJob j){ return new ReviewDto(j.id, j.pullRequest.repository.fullName, j.pullRequest.title, j.pullRequest.githubPrNumber,
    j.status.name(), j.scoringMode.name(), j.riskScore, j.errorMessage, findings.findByReviewJobOrderBySeverityAscIdAsc(j).stream().map(this::toDto).toList(),
    j.trace == null ? null : j.trace.coverage(), j.trace); }
  /** Installations the caller may see, per DashboardScope. */
  private List<Installation> visibleInstallations(String auth){
    return installations.findByAccountLoginIgnoreCase(scope.visibleAccountLogin(auth)); }
  private static Set<Long> idsOf(List<Installation> visible){
    Set<Long> ids = new HashSet<>(); visible.forEach(i -> ids.add(i.id)); return ids; }
  private static boolean visible(ReviewJob j, Set<Long> visibleInstallationIds){
    return j.pullRequest != null && j.pullRequest.repository != null && j.pullRequest.repository.installation != null
      && visibleInstallationIds.contains(j.pullRequest.repository.installation.id); }
  @GetMapping("/health") public Map<String,String> health(){ return Map.of("status","ok","service","pr-review-agent"); }
  @GetMapping("/installations") public List<Map<String,Object>> installations(
      @RequestHeader(value="Authorization", required=false) String auth){
    return visibleInstallations(auth).stream().map(i->Map.<String,Object>of("id",i.id,"accountLogin",i.accountLogin,
      "repos",repositories.findByInstallation(i).stream().map(r->r.fullName).toList())).toList(); }
  @GetMapping("/reviews") public List<ReviewDto> reviews(@RequestParam(required=false) String severity,
      @RequestHeader(value="Authorization", required=false) String auth){
    Set<Long> visibleIds = idsOf(visibleInstallations(auth));
    return jobs.findAllByOrderByCreatedAtDesc().stream().filter(j->visible(j, visibleIds)).map(this::toDto)
      .filter(r->severity==null||r.findings().stream().anyMatch(f->f.severity().equalsIgnoreCase(severity))).toList(); }
  @GetMapping("/reviews/{id}") public ReviewDto review(@PathVariable Long id,
      @RequestHeader(value="Authorization", required=false) String auth){
    Set<Long> visibleIds = idsOf(visibleInstallations(auth));
    return jobs.findById(id).filter(j->visible(j, visibleIds)).map(this::toDto)
      .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND)); }
  @GetMapping("/stats") public Map<String,Object> stats(
      @RequestHeader(value="Authorization", required=false) String auth){
    List<Installation> visibleInstallations = visibleInstallations(auth);
    Set<Long> visibleIds = idsOf(visibleInstallations);
    var visibleJobs = jobs.findAll().stream().filter(j->visible(j, visibleIds)).toList();
    long done = visibleJobs.stream().filter(j->j.status==Enums.JobStatus.DONE).count();
    Map<String,Long> bySeverity=new LinkedHashMap<>();
    for(var s: Enums.Severity.values()) bySeverity.put(s.name(), 0L);
    visibleJobs.forEach(j->findings.findByReviewJobOrderBySeverityAscIdAsc(j).forEach(f->bySeverity.merge(f.severity.name(),1L,Long::sum)));
    long repoCount = visibleInstallations.stream().mapToLong(i->repositories.findByInstallation(i).size()).sum();
    return Map.of("totalReviews",visibleJobs.size(),"completed",done,"findingsBySeverity",bySeverity,
      "repos",repoCount,"installations",visibleInstallations.size()); }
}
