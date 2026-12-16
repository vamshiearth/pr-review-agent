package com.vamshi.pragent;
import com.vamshi.pragent.domain.*; import com.vamshi.pragent.repo.*;
import org.junit.jupiter.api.BeforeEach; import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest; import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
/** Dashboard scoping (Dec 15, 2026): the GitHub App is public now, so the
 *  dashboard read API must never expose one installation's data to another
 *  account or to anonymous visitors. Anonymous callers see ONLY the app
 *  owner's (vamshiearth) installations; a signed-in caller sees ONLY their
 *  own; a signed-in caller with no installations sees empty data. Stats are
 *  computed over the visible set only. */
@SpringBootTest(properties = {
  "spring.datasource.url=jdbc:h2:mem:scopingdb;DB_CLOSE_DELAY=-1",
  "spring.datasource.driver-class-name=org.h2.Driver",
  "spring.datasource.username=sa",
  "spring.datasource.password=",
  "spring.jpa.hibernate.ddl-auto=create-drop",
  "spring.flyway.enabled=false"
}) @AutoConfigureMockMvc @ActiveProfiles("test")
class DashboardScopingTest {
  @Autowired MockMvc mvc;
  @Autowired InstallationRepository installations; @Autowired RepositoryRecordRepository repositories;
  @Autowired PullRequestRepository pullRequests; @Autowired ReviewJobRepository jobs;
  @Autowired FindingRepository findings; @Autowired AppUserRepository users;
  Long ownerJobId; Long strangerJobId;

  @BeforeEach void seed(){
    findings.deleteAll(); jobs.deleteAll(); pullRequests.deleteAll(); repositories.deleteAll(); installations.deleteAll(); users.deleteAll();
    var owner = installation(1001L, "vamshiearth");
    var stranger = installation(1002L, "someoneelse");
    var ownerRepo = repo(owner, 2001L, "vamshiearth/CloudPilot");
    var strangerRepo = repo(stranger, 2002L, "someoneelse/secretproj");
    ownerJobId = job(ownerRepo, 11, "Owner PR", Enums.Severity.BLOCKER);
    strangerJobId = job(strangerRepo, 22, "Stranger PR", Enums.Severity.WARNING);
    user(555L, "someoneelse", "tok-stranger");
    user(777L, "newcomer", "tok-newcomer");
  }
  Installation installation(Long ghId, String login){
    var i = new Installation(); i.githubInstallationId = ghId; i.accountLogin = login; return installations.save(i); }
  RepositoryRecord repo(Installation inst, Long ghId, String fullName){
    var r = new RepositoryRecord(); r.installation = inst; r.githubRepoId = ghId; r.fullName = fullName; return repositories.save(r); }
  Long job(RepositoryRecord repo, int prNumber, String title, Enums.Severity sev){
    var pr = new PullRequestRecord(); pr.repository = repo; pr.githubPrNumber = prNumber; pr.title = title; pullRequests.save(pr);
    var j = new ReviewJob(); j.pullRequest = pr; j.status = Enums.JobStatus.DONE; j.scoringMode = Enums.ScoringMode.RULES; jobs.save(j);
    var f = new Finding(); f.reviewJob = j; f.filePath = "src/A.java"; f.severity = sev; f.category = Enums.Category.SECURITY; f.message = "m"; findings.save(f);
    return j.id; }
  void user(Long ghId, String login, String token){
    var u = new AppUser(); u.githubId = ghId; u.login = login; u.sessionToken = token; users.save(u); }

  @Test void mixedTraceRoundTripsWithTheSameAccessRulesAsFindings() throws Exception {
    var owner = jobs.findById(ownerJobId).orElseThrow();
    owner.scoringMode = Enums.ScoringMode.MIXED;
    owner.trace = new ReviewTrace(true, 2, java.util.List.of(
      new ReviewTrace.FileResult("src/A.java", Enums.ScoringMode.LLM, 1, 202, 200, null, null),
      new ReviewTrace.FileResult("src/B.java", Enums.ScoringMode.RULES, 3, 301, 100, 429, "HTTP_ERROR")),
      java.util.Map.of("analysis", 301L, "total", 411L));
    jobs.saveAndFlush(owner);
    mvc.perform(get("/api/reviews/" + ownerJobId)).andExpect(status().isOk())
      .andExpect(jsonPath("$.scoringMode").value("MIXED"))
      .andExpect(jsonPath("$.coverage.percent").value(50))
      .andExpect(jsonPath("$.coverage.retries").value(2))
      .andExpect(jsonPath("$.trace.files[1].httpStatus").value(429))
      .andExpect(jsonPath("$.trace.timingsMs.total").value(411));
    mvc.perform(get("/api/reviews").header("Authorization", "Bearer tok-stranger"))
      .andExpect(jsonPath("$[0].coverage").value(nullValue()))
      .andExpect(jsonPath("$[0].trace").value(nullValue()))
      .andExpect(content().string(not(containsString("src/B.java"))));
  }

  @Test void anonymousSeesOnlyOwnerInstallations() throws Exception {
    mvc.perform(get("/api/installations")).andExpect(status().isOk())
      .andExpect(jsonPath("$", hasSize(1)))
      .andExpect(jsonPath("$[0].accountLogin").value("vamshiearth"))
      .andExpect(content().string(not(containsString("someoneelse"))));
  }
  @Test void anonymousReviewsAndStatsCoverOnlyOwnerData() throws Exception {
    mvc.perform(get("/api/reviews")).andExpect(status().isOk())
      .andExpect(jsonPath("$", hasSize(1)))
      .andExpect(jsonPath("$[0].repo").value("vamshiearth/CloudPilot"))
      .andExpect(content().string(not(containsString("secretproj"))));
    mvc.perform(get("/api/stats")).andExpect(status().isOk())
      .andExpect(jsonPath("$.totalReviews").value(1))
      .andExpect(jsonPath("$.installations").value(1))
      .andExpect(jsonPath("$.repos").value(1))
      .andExpect(jsonPath("$.findingsBySeverity.BLOCKER").value(1))
      .andExpect(jsonPath("$.findingsBySeverity.WARNING").value(0));
  }
  @Test void signedInStrangerSeesOnlyTheirOwnData() throws Exception {
    mvc.perform(get("/api/installations").header("Authorization", "Bearer tok-stranger"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$", hasSize(1)))
      .andExpect(jsonPath("$[0].accountLogin").value("someoneelse"))
      .andExpect(content().string(not(containsString("CloudPilot"))));
    mvc.perform(get("/api/reviews").header("Authorization", "Bearer tok-stranger"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$", hasSize(1)))
      .andExpect(jsonPath("$[0].repo").value("someoneelse/secretproj"));
    mvc.perform(get("/api/stats").header("Authorization", "Bearer tok-stranger"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.totalReviews").value(1))
      .andExpect(jsonPath("$.installations").value(1))
      .andExpect(jsonPath("$.findingsBySeverity.WARNING").value(1))
      .andExpect(jsonPath("$.findingsBySeverity.BLOCKER").value(0));
  }
  @Test void crossInstallationReviewByIdIsNotFound() throws Exception {
    mvc.perform(get("/api/reviews/" + ownerJobId).header("Authorization", "Bearer tok-stranger"))
      .andExpect(status().isNotFound());
    mvc.perform(get("/api/reviews/" + strangerJobId)).andExpect(status().isNotFound());
    mvc.perform(get("/api/reviews/" + ownerJobId)).andExpect(status().isOk());
  }
  @Test void signedInUserWithoutInstallationsSeesEmpty() throws Exception {
    mvc.perform(get("/api/installations").header("Authorization", "Bearer tok-newcomer"))
      .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    mvc.perform(get("/api/reviews").header("Authorization", "Bearer tok-newcomer"))
      .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    mvc.perform(get("/api/stats").header("Authorization", "Bearer tok-newcomer"))
      .andExpect(status().isOk())
      .andExpect(jsonPath("$.totalReviews").value(0))
      .andExpect(jsonPath("$.installations").value(0))
      .andExpect(jsonPath("$.repos").value(0));
  }
}
