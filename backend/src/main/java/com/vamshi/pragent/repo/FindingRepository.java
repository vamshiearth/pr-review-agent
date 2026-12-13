package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.*; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface FindingRepository extends JpaRepository<Finding,Long>{
  List<Finding> findByReviewJobOrderBySeverityAscIdAsc(ReviewJob j); List<Finding> findByReviewJobAndSeverity(ReviewJob j, Enums.Severity s); long countByReviewJob(ReviewJob j); }
