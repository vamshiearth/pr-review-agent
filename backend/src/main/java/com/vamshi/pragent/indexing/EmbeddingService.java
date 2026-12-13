
package com.vamshi.pragent.indexing;
import java.util.List;
/** Embedding provider interface. The pgvector retrieval query lives behind
 *  this boundary; until EMBEDDING_ENABLED=true and the vector column exists,
 *  PatternRetriever uses keyword search over RepoChunk rows instead. */
public interface EmbeddingService {
  boolean isEnabled();
  List<Double> embed(String text) throws Exception;
}
