
package com.vamshi.pragent.indexing;
import com.vamshi.pragent.domain.RepositoryRecord; import com.vamshi.pragent.repo.*;
import org.springframework.stereotype.Service; import java.util.*;
/** Retrieves existing repo patterns relevant to a changed file.
 *  Fallback implementation: keyword search over indexed chunks (service /
 *  repository / transactional conventions). Output is injected into the LLM
 *  prompt and cited in findings as patternReference. */
@Service public class PatternRetriever {
  private final RepoChunkRepository chunks;
  public PatternRetriever(RepoChunkRepository c){ chunks=c; }
  public String contextFor(RepositoryRecord repo, String changedPath){
    List<String> keys = changedPath.contains("Controller")? List.of("@Transactional","Service","repository")
      : changedPath.contains("Service")? List.of("@Transactional","findBy","EntityManager")
      : List.of("class","Repository","Service");
    StringBuilder sb=new StringBuilder(); int found=0;
    for(String k: keys){ for(var ch: chunks.findByRepositoryAndContentContainingIgnoreCase(repo,k)){
      if(found>=3) break; sb.append("--- ").append(ch.filePath).append("\n").append(ch.content.substring(0,Math.min(600,ch.content.length()))).append("\n"); found++; } }
    return sb.length()==0? "(no indexed repo patterns yet — run indexing or this is a first review)" : sb.toString(); }
}
