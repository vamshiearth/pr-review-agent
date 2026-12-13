
package com.vamshi.pragent.llm;
import com.vamshi.pragent.diff.DiffParser; import com.vamshi.pragent.review.FindingDraft;
import java.util.List;
/** Adapter pattern (same as Vamshi's VJ LLM work): review logic never talks
 *  to a provider directly. Swap providers by adding an implementation. */
public interface LlmAdapter {
  boolean isConfigured();
  List<FindingDraft> reviewFile(String repoFullName, DiffParser.FileDiff file, String repoPatternContext) throws Exception;
}
