package com.vamshi.pragent.repo;

import com.vamshi.pragent.domain.RepoChunk;
import com.vamshi.pragent.domain.RepositoryRecord;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface RepoChunkRepository extends JpaRepository<RepoChunk, Long> {
  List<RepoChunk> findByRepositoryAndChunkIndexAndFilePathEndingWith(RepositoryRecord repo, int index, String end, Pageable page);

  @Modifying @Query("delete from RepoChunk c where c.repository = :repo")
  void deleteByRepository(@Param("repo") RepositoryRecord repo);
}
