package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PullRequestRepository extends JpaRepository<PullRequestRecord, Long> {
  Optional<PullRequestRecord> findByRepositoryAndGithubPrNumber(RepositoryRecord repository, int number);

  /** Asked again and again while a review runs, so it does not come from memory. */
  @Query("select p.state from PullRequestRecord p where p.id = :id")
  Enums.PullRequestState stateOf(@Param("id") Long id);

  @Modifying @Query("delete from PullRequestRecord p where p.repository.id in (select r.id from RepositoryRecord r where r.installation = :installation)")
  void deleteByInstallation(@Param("installation") Installation installation);
}
