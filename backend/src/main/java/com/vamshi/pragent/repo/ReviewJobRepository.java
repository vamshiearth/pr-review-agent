package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.*; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ReviewJobRepository extends JpaRepository<ReviewJob,Long>{
  List<ReviewJob> findAllByOrderByCreatedAtDesc(); List<ReviewJob> findByPullRequest_RepositoryOrderByCreatedAtDesc(RepositoryRecord r); }
