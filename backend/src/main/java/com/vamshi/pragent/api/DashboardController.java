
package com.vamshi.pragent.api;
import com.vamshi.pragent.domain.*; import com.vamshi.pragent.repo.*;
import org.springframework.http.HttpStatus; import org.springframework.web.bind.annotation.*; import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
/** Read API for the React dashboard. The read API is public for the
 *  portfolio demo; GitHub OAuth sign-in (AuthController) provides
 *  identity/profile only and does not gate these endpoints. */
@RestController @RequestMapping("/api") @CrossOrigin(origins="*") @Transactional(readOnly=true)
public class DashboardController {
  private final InstallationRepository installations; private final RepositoryRecordRepository repositories;
  private final ReviewJobRepository jobs; private final FindingRepository findings;
  public DashboardController(InstallationRepository i, RepositoryRecordRepository r, ReviewJobRepository j, FindingRepository f){
    installations=i; repositories=r; jobs=j; findings=f; }
  public record FindingDto(Long id,String filePath,Integer line,String severity,String category,String message,String suggestedFix,String patternReference){}
  public record ReviewDto(Long id,String repo,String prTitle,int prNumber,String status,String scoringMode,Integer riskScore,
                          String errorMessage,List<FindingDto> findings){}
  private FindingDto toDto(Finding f){ return new FindingDto(f.id,f.filePath,f.line,f.severity.name(),f.category.name(),f.message,f.suggestedFix,f.patternReference); }
  private ReviewDto toDto(ReviewJob j){ return new ReviewDto(j.id, j.pullRequest.repository.fullName, j.pullRequest.title, j.pullRequest.githubPrNumber,
    j.status.name(), j.scoringMode.name(), j.riskScore, j.errorMessage, findings.findByReviewJobOrderBySeverityAscIdAsc(j).stream().map(this::toDto).toList()); }
  @GetMapping("/health") public Map<String,String> health(){ return Map.of("status","ok","service","pr-review-agent"); }
  @GetMapping("/installations") public List<Map<String,Object>> installations(){
    return installations.findAll().stream().map(i->Map.<String,Object>of("id",i.id,"accountLogin",i.accountLogin,
      "repos",repositories.findByInstallation(i).stream().map(r->r.fullName).toList())).toList(); }
  @GetMapping("/reviews") public List<ReviewDto> reviews(@RequestParam(required=false) String severity){
    return jobs.findAllByOrderByCreatedAtDesc().stream().map(this::toDto)
      .filter(r->severity==null||r.findings().stream().anyMatch(f->f.severity().equalsIgnoreCase(severity))).toList(); }
  @GetMapping("/reviews/{id}") public ReviewDto review(@PathVariable Long id){
    return jobs.findById(id).map(this::toDto).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND)); }
  @GetMapping("/stats") public Map<String,Object> stats(){
    var all=jobs.findAll(); long done=all.stream().filter(j->j.status==Enums.JobStatus.DONE).count();
    Map<String,Long> bySeverity=new LinkedHashMap<>();
    for(var s: Enums.Severity.values()) bySeverity.put(s.name(), 0L);
    all.forEach(j->findings.findByReviewJobOrderBySeverityAscIdAsc(j).forEach(f->bySeverity.merge(f.severity.name(),1L,Long::sum)));
    return Map.of("totalReviews",all.size(),"completed",done,"findingsBySeverity",bySeverity,
      "repos",repositories.count(),"installations",installations.count()); }
}
