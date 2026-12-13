package com.vamshi.pragent.repo;
import com.vamshi.pragent.domain.*; import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface RepositoryRecordRepository extends JpaRepository<RepositoryRecord,Long>{
  Optional<RepositoryRecord> findByGithubRepoId(Long id); Optional<RepositoryRecord> findByFullName(String n); List<RepositoryRecord> findByInstallation(Installation i); }
