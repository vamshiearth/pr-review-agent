package com.vamshi.pragent;
import com.vamshi.pragent.domain.*; import com.vamshi.pragent.indexing.PatternRetriever;
import com.vamshi.pragent.repo.RepoChunkRepository;
import org.junit.jupiter.api.Test; import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
/** One index existence check per review, then up to three matched chunks per file. */
class PatternRetrieverTest {

  RepositoryRecord repo(){ var r=new RepositoryRecord(); r.id=5L; r.fullName="a/b"; return r; }
  RepoChunk chunk(String path, String content){ var c=new RepoChunk(); c.filePath=path; c.content=content; return c; }

  @Test void noChunksShortCircuitsWithoutLikeScans(){
    var chunks=mock(RepoChunkRepository.class); var repo=repo();
    when(chunks.existsByRepository(repo)).thenReturn(false);
    assertFalse(new PatternRetriever(chunks).hasPatterns(repo));
    verify(chunks, never()).findByRepositoryAndContentContainingIgnoreCase(any(), anyString());
    verify(chunks, never()).findByRepositoryAndContentContainingIgnoreCase(any(), anyString(), any(Pageable.class)); }

  @Test void chunksPresentQueriesAreCappedAtThreeAndContextIsCappedToo(){
    var chunks=mock(RepoChunkRepository.class); var repo=repo();
    when(chunks.findByRepositoryAndContentContainingIgnoreCase(eq(repo), anyString(), any(Pageable.class)))
      .thenReturn(List.of(chunk("src/A.java","alpha content"), chunk("src/B.java","beta content"),
                          chunk("src/C.java","gamma content")));
    String ctx=new PatternRetriever(chunks).contextFor(repo, "src/Foo.java");
    assertTrue(ctx.contains("alpha content") && ctx.contains("beta content") && ctx.contains("gamma content"));
    // Exactly 3 chunks in the context even though every keyword matched 3.
    assertEquals(3, ctx.split("--- ").length - 1);
    ArgumentCaptor<Pageable> cap=ArgumentCaptor.forClass(Pageable.class);
    verify(chunks, atLeastOnce()).findByRepositoryAndContentContainingIgnoreCase(eq(repo), anyString(), cap.capture());
    assertEquals(3, cap.getValue().getPageSize()); }
}
