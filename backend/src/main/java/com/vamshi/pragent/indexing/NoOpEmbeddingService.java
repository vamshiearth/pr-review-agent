
package com.vamshi.pragent.indexing;
import org.springframework.stereotype.Component; import java.util.List;
@Component public class NoOpEmbeddingService implements EmbeddingService {
  public boolean isEnabled(){ return false; }
  public List<Double> embed(String text){ throw new IllegalStateException("Embeddings not enabled; sampling fallback is active."); }
}
