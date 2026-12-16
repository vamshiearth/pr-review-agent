package com.vamshi.pragent.indexing;
import com.vamshi.pragent.domain.RepositoryRecord; import com.vamshi.pragent.repo.*;
import org.springframework.data.domain.PageRequest; import org.springframework.stereotype.Service; import java.util.*;
/** Retrieves existing repo patterns relevant to a changed file.
 *  Fallback implementation: keyword search over indexed chunks (service /
 *  repository / transactional conventions). Output is injected into the LLM
 *  prompt and cited in findings as patternReference. */
@Service public class PatternRetriever {
  static final String NO_PATTERNS="(no indexed repo patterns yet — run indexing or this is a first review)";
  private final RepoChunkRepository chunks;
  public PatternRetriever(RepoChunkRepository c){ chunks=c; }
  public String contextFor(RepositoryRecord repo, String changedPath){
    // Fast path: most repos have NO indexed chunks (RepoIndexer has no
    // caller in the review path), and the old code proved that per file by
    // running 3 unbounded LIKE %..% scans that returned nothing. One count
    // query replaces those 3N full scans per review.
    if(chunks.countByRepository(repo)==0) return NO_PATTERNS;
    List<String> keys = changedPath.contains("Controller")? List.of("@Transactional","Service","repository")
      : changedPath.contains("Service")? List.of("@Transactional","findBy","EntityManager")
      : List.of("class","Repository","Service");
    StringBuilder sb=new StringBuilder(); int found=0;
    for(String k: keys){ if(found>=3) break;
      // LIMIT 3 in the query itself: the old derived query loaded EVERY
      // matching chunk into memory just to keep the first 3.
      for(var ch: chunks.findByRepositoryAndContentContainingIgnoreCase(repo,k,PageRequest.of(0,3))){
      if(found>=3) break; sb.append("--- ").append(ch.filePath).append("\n").append(ch.content.substring(0,Math.min(600,ch.content.length()))).append("\n"); found++; } }
    return sb.length()==0? NO_PATTERNS : sb.toString(); }
}
