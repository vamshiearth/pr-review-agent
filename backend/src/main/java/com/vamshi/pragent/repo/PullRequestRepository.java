package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PullRequestRepository extends JpaRepository<PullRequestRecord, Long> {
  Optional<PullRequestRecord> findByRepositoryAndGithubPrNumber(RepositoryRecord repository, int number);

  /** Asked again and again while a review runs, so it does not come from memory. */
  @Query("select p.state from PullRequestRecord p where p.id = :id")
  Enums.PullRequestState stateOf(@Param("id") Long id);

  /** Open as far as we know, and nothing was heard about them for a while. */
  @Query("select p from PullRequestRecord p where p.state = com.vamshi.pragent.domain.Enums.PullRequestState.OPEN and p.updatedAt < :before "
      + "and p.repository.installation.removedAt is null order by p.updatedAt")
  List<PullRequestRecord> quiet(@Param("before") Instant before, Pageable page);

  @Transactional @Modifying @Query("update PullRequestRecord p set p.state = :state, p.updatedAt = :now where p.id = :id")
  void setState(@Param("id") Long id, @Param("state") Enums.PullRequestState state, @Param("now") Instant now);

  @Modifying @Query("delete from PullRequestRecord p where p.repository.id in (select r.id from RepositoryRecord r where r.installation = :installation)")
  void deleteByInstallation(@Param("installation") Installation installation);
}
