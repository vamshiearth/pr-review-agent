package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

public interface RepositoryRecordRepository extends JpaRepository<RepositoryRecord, Long> {
  Optional<RepositoryRecord> findByGithubRepoId(Long id);

  List<RepositoryRecord> findByInstallation(Installation installation);

  @Query("""
      select r from RepositoryRecord r where r.installation.id in :installations and r.active = true
        and (:privateToo = true or r.isPrivate = false) order by lower(r.fullName)""")
  List<RepositoryRecord> visible(@Param("installations") Collection<Long> installations, @Param("privateToo") boolean privateToo);

  // Updates of one column, because a review holds its copy of the row for minutes.
  @Transactional @Modifying(clearAutomatically = true)
  @Query("update RepositoryRecord r set r.configText = :text where r.id = :id")
  void rememberConfig(@Param("id") Long id, @Param("text") String text);

  @Transactional @Modifying(clearAutomatically = true)
  @Query("update RepositoryRecord r set r.indexedAt = :when where r.id = :id")
  void rememberIndexed(@Param("id") Long id, @Param("when") Instant when);

  @Transactional @Modifying(clearAutomatically = true)
  @Query("update RepositoryRecord r set r.isPrivate = :hidden where r.id = :id")
  void setPrivate(@Param("id") Long id, @Param("hidden") boolean hidden);

  @Modifying @Query("delete from RepositoryRecord r where r.installation = :installation")
  void deleteByInstallation(@Param("installation") Installation installation);
}
