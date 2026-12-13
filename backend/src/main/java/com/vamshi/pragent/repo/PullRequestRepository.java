package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.*; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface PullRequestRepository extends JpaRepository<PullRequestRecord,Long>{
  Optional<PullRequestRecord> findByRepositoryAndGithubPrNumber(RepositoryRecord r,int n); }
