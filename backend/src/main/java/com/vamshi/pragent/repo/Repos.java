
package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.*; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public final class Repos { private Repos(){}
  public interface Installations extends JpaRepository<Installation,Long>{ Optional<Installation> findByGithubInstallationId(Long id); }
  public interface Repositories extends JpaRepository<RepositoryRecord,Long>{
    Optional<RepositoryRecord> findByGithubRepoId(Long id); Optional<RepositoryRecord> findByFullName(String n); List<RepositoryRecord> findByInstallation(Installation i); }
  public interface Deliveries extends JpaRepository<WebhookDelivery,String>{}
  public interface Users extends JpaRepository<AppUser,Long>{
    Optional<AppUser> findByGithubId(Long id); Optional<AppUser> findBySessionToken(String t); }
  public interface PullRequests extends JpaRepository<PullRequestRecord,Long>{
    Optional<PullRequestRecord> findByRepositoryAndGithubPrNumber(RepositoryRecord r,int n); }
  public interface Jobs extends JpaRepository<ReviewJob,Long>{
    List<ReviewJob> findAllByOrderByCreatedAtDesc(); List<ReviewJob> findByPullRequest_RepositoryOrderByCreatedAtDesc(RepositoryRecord r); }
  public interface Findings extends JpaRepository<Finding,Long>{
    List<Finding> findByReviewJobOrderBySeverityAscIdAsc(ReviewJob j); List<Finding> findByReviewJobAndSeverity(ReviewJob j, Enums.Severity s); long countByReviewJob(ReviewJob j); }
  public interface Chunks extends JpaRepository<RepoChunk,Long>{
    List<RepoChunk> findByRepository(RepositoryRecord r); void deleteByRepository(RepositoryRecord r);
    List<RepoChunk> findByRepositoryAndContentContainingIgnoreCase(RepositoryRecord r,String q); }
}
