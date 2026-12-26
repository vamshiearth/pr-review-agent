package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.*;
import com.vamshi.pragent.domain.Enums.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface FindingRepository extends JpaRepository<Finding, Long> {
  record SeverityCount(Long review, Severity severity, Long count) {}

  record CategoryCount(Category category, Severity severity, Long count) {}

  List<Finding> findByReviewJobOrderBySeverityAscIdAsc(ReviewJob job);

  long countByReviewJob(ReviewJob job);

  @Query("""
      select new com.vamshi.pragent.repo.FindingRepository$SeverityCount(f.reviewJob.id, f.severity, count(f))
      from Finding f where f.reviewJob.id in :reviews group by f.reviewJob.id, f.severity""")
  List<SeverityCount> countBySeverity(@Param("reviews") Collection<Long> reviews);

  @Query("""
      select new com.vamshi.pragent.repo.FindingRepository$CategoryCount(f.category, f.severity, count(f))
      from Finding f where f.reviewJob.id in :reviews and f.carried = false group by f.category, f.severity""")
  List<CategoryCount> countByCategory(@Param("reviews") Collection<Long> reviews);

  @Modifying @Query("""
      delete from Finding f where f.reviewJob.id in (select j.id from ReviewJob j
        where j.pullRequest.repository.installation = :installation)""")
  void deleteByInstallation(@Param("installation") Installation installation);
}
