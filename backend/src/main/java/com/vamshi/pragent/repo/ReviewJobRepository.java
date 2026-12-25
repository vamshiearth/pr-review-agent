package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.*; import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.*; import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant; import java.util.*;
public interface ReviewJobRepository extends JpaRepository<ReviewJob,Long>{
  List<ReviewJob> findAllByOrderByCreatedAtDesc(); List<ReviewJob> findByPullRequest_RepositoryOrderByCreatedAtDesc(RepositoryRecord r);

  /** Statuses of a job that still has work to do. */
  Set<Enums.JobStatus> UNFINISHED = Set.of(Enums.JobStatus.QUEUED, Enums.JobStatus.RUNNING);

  @Query("select j from ReviewJob j where j.status in :unfinished and j.updatedAt < :staleBefore order by j.id")
  List<ReviewJob> findAbandoned(@Param("unfinished") Collection<Enums.JobStatus> unfinished,
                                @Param("staleBefore") Instant staleBefore);

  /** Takes over an abandoned job. When two instances try, only one gets 1 back. */
  @Transactional @Modifying(clearAutomatically=true)
  @Query("update ReviewJob j set j.updatedAt = :now where j.id = :id and j.updatedAt < :staleBefore and j.status in :unfinished")
  int claimAbandoned(@Param("id") Long id, @Param("unfinished") Collection<Enums.JobStatus> unfinished,
                     @Param("staleBefore") Instant staleBefore, @Param("now") Instant now);

  /** Tells other instances that these jobs are still being worked on. */
  @Transactional @Modifying(clearAutomatically=true)
  @Query("update ReviewJob j set j.updatedAt = :now where j.id in :ids and j.status in :unfinished")
  int heartbeat(@Param("ids") Collection<Long> ids, @Param("unfinished") Collection<Enums.JobStatus> unfinished,
                @Param("now") Instant now);
}
