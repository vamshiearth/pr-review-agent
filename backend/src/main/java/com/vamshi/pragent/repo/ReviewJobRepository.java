package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.domain.Enums.JobStatus;
import com.vamshi.pragent.domain.Enums.Severity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

public interface ReviewJobRepository extends JpaRepository<ReviewJob, Long> {
  /** Statuses of a job that still has work to do. */
  Set<JobStatus> UNFINISHED = Set.of(JobStatus.QUEUED, JobStatus.RUNNING);

  String ROW = """
      select new com.vamshi.pragent.repo.ReviewRow(j.id, r.fullName, r.isPrivate, p.githubPrNumber, p.title, p.author,
        p.htmlUrl, p.state, j.status, j.scoringMode, j.riskScore, j.errorMessage, j.headSha, j.files, j.aiFiles,
        j.createdAt, j.startedAt, j.finishedAt)
      from ReviewJob j join j.pullRequest p join p.repository r
      """;

  @Query(ROW + """
      where r.installation.id in :installations and (:privateToo = true or r.isPrivate = false)
        and j.id < :before and j.status in :statuses and (:repo = '' or r.fullName = :repo)
        and (:text = '' or lower(p.title) like concat('%', :text, '%') or lower(p.author) like concat('%', :text, '%')
          or lower(r.fullName) like concat('%', :text, '%') or concat('#', p.githubPrNumber) = :text)
        and (:latest = false or j.id = (select max(n.id) from ReviewJob n where n.pullRequest = p))
        and (:anySeverity = true or exists (select f.id from Finding f where f.reviewJob = j and f.severity = :severity))
      order by j.id desc""")
  List<ReviewRow> search(@Param("installations") Collection<Long> installations, @Param("privateToo") boolean privateToo,
                         @Param("before") long before, @Param("statuses") Collection<JobStatus> statuses,
                         @Param("repo") String repo, @Param("text") String text, @Param("latest") boolean latest,
                         @Param("anySeverity") boolean anySeverity, @Param("severity") Severity severity, Pageable page);

  @Query(ROW + "where p = :pullRequest order by j.id desc")
  List<ReviewRow> history(@Param("pullRequest") PullRequestRecord pullRequest);

  @Query(ROW + """
      where r.installation.id in :installations and (:privateToo = true or r.isPrivate = false)
        and j.status = com.vamshi.pragent.domain.Enums$JobStatus.DONE and j.createdAt >= :since
      order by j.id desc""")
  List<ReviewRow> doneSince(@Param("installations") Collection<Long> installations, @Param("privateToo") boolean privateToo,
                            @Param("since") Instant since, Pageable page);

  Optional<ReviewJob> findFirstByPullRequestAndStatusAndIdLessThanOrderByIdDesc(PullRequestRecord pr, JobStatus status, Long id);

  Optional<ReviewJob> findFirstByPullRequestAndStatusInOrderByIdDesc(PullRequestRecord pr, Collection<JobStatus> statuses);

  boolean existsByPullRequestAndIdGreaterThan(PullRequestRecord pr, Long id);

  long countByStatusIn(Collection<JobStatus> statuses);

  /** A job in a queue does not have to wait for its turn to hear that it is not wanted any more. */
  @Transactional @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("""
      update ReviewJob j set j.status = com.vamshi.pragent.domain.Enums$JobStatus.REPLACED, j.errorMessage = :reason,
        j.finishedAt = :now, j.updatedAt = :now
      where j.pullRequest = :pullRequest and j.id < :before and j.status = com.vamshi.pragent.domain.Enums$JobStatus.QUEUED""")
  int replaceQueued(@Param("pullRequest") PullRequestRecord pullRequest, @Param("before") long before,
                    @Param("reason") String reason, @Param("now") Instant now);

  @Query("select j from ReviewJob j where j.status in :unfinished and j.updatedAt < :staleBefore order by j.id")
  List<ReviewJob> findAbandoned(@Param("unfinished") Collection<JobStatus> unfinished,
                                @Param("staleBefore") Instant staleBefore);

  /** Takes over an abandoned job. When two instances try, only one gets 1 back. */
  @Transactional @Modifying(clearAutomatically = true)
  @Query("update ReviewJob j set j.updatedAt = :now where j.id = :id and j.updatedAt < :staleBefore and j.status in :unfinished")
  int claimAbandoned(@Param("id") Long id, @Param("unfinished") Collection<JobStatus> unfinished,
                     @Param("staleBefore") Instant staleBefore, @Param("now") Instant now);

  /** Tells other instances that these jobs are still being worked on. */
  @Transactional @Modifying(clearAutomatically = true)
  @Query("update ReviewJob j set j.updatedAt = :now where j.id in :ids and j.status in :unfinished")
  int heartbeat(@Param("ids") Collection<Long> ids, @Param("unfinished") Collection<JobStatus> unfinished,
                @Param("now") Instant now);

  @Modifying @Query("delete from ReviewJob j where j.pullRequest.id in (select p.id from PullRequestRecord p where p.repository.installation = :installation)")
  void deleteByInstallation(@Param("installation") Installation installation);
}
