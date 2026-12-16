
package com.vamshi.pragent.llm;
import com.fasterxml.jackson.databind.*; import com.vamshi.pragent.config.AppProperties;
import com.vamshi.pragent.diff.DiffParser; import com.vamshi.pragent.domain.Enums; import com.vamshi.pragent.review.FindingDraft;
import org.springframework.http.client.JdkClientHttpRequestFactory; import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient; import java.net.http.HttpClient; import java.time.Duration; import java.util.*;
/** OpenAI-compatible chat-completions adapter. Works with OpenAI and any
 *  provider exposing the same API shape via LLM_BASE_URL. Expects the model
 *  to return a JSON array of findings; malformed output yields no findings
 *  for that file rather than a crash (documented failure mode). */
@Component public class OpenAiCompatibleAdapter implements LlmAdapter {
  private final AppProperties props; private final ObjectMapper json=new ObjectMapper();
  private final RestClient http;
  public OpenAiCompatibleAdapter(AppProperties props){ this.props=props;
    // One shared client with explicit timeouts. The old code built a fresh
    // RestClient.create() per file with NO timeouts anywhere: a hung
    // provider connection pinned a review thread indefinitely (the review
    // pool has only 2 core threads). Measured healthy calls take ~25 s, so
    // a 150 s read cap only fires on a genuinely stuck call — which then
    // takes the normal per-file rules fallback instead of hanging forever.
    var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    factory.setReadTimeout(Duration.ofSeconds(150));
    this.http=RestClient.builder().requestFactory(factory).build(); }
  public boolean isConfigured(){ return props.llm().configured(); }
  static final String RUBRIC="""
    You are a senior reviewer. Rubric categories: CORRECTNESS, NULL_SAFETY, N_PLUS_ONE,
    TRANSACTION, SECURITY, MISSING_TEST, STYLE, PERFORMANCE.
    Severity: BLOCKER = bug/security/data-loss, WARNING = likely problem, NIT = minor.
    Return ONLY a JSON array: [{"line":int,"severity":"BLOCKER|WARNING|NIT","category":"...",
    "message":"...","suggestedFix":"replacement code or null"}]. No prose outside JSON.
    Only flag added lines. Reference repo patterns from the context when relevant.""";
  /** Builds the per-file prompt. The patch is truncated to the configured
   *  max-file-chars so a huge file (vendored dump, generated code, big JSON)
   *  cannot blow the model's context window and fail the whole review. */
  public static String buildPrompt(String repo, DiffParser.FileDiff file, String ctx, int maxFileChars){
    String patch=file.patch();
    if(maxFileChars>0 && patch.length()>maxFileChars) patch=patch.substring(0,maxFileChars)+"\n... [truncated]";
    return RUBRIC+"\nRepo: "+repo+"\nRepo pattern context:\n"+ctx+"\nDiff for "+file.path()+":\n"+patch; }
  public List<FindingDraft> reviewFile(String repo, DiffParser.FileDiff file, String ctx) throws Exception {
    String prompt=buildPrompt(repo, file, ctx, props.review().maxFileChars());
    Map<String,Object> body=Map.of("model",props.llm().model(),"temperature",0.1,
      "messages",List.of(Map.of("role","user","content",prompt)));
    Map<?,?> res=http.post().uri(props.llm().baseUrl()+"/chat/completions")
      .header("Authorization","Bearer "+props.llm().apiKey()).body(body).retrieve().body(Map.class);
    Object msg=((Map<?,?>)((List<?>)res.get("choices")).get(0)).get("message");
    String content= msg instanceof Map<?,?> mm ? (String)mm.get("content") : null;
    if(content==null) return List.of();
    int a=content.indexOf('['), b=content.lastIndexOf(']'); if(a<0||b<=a) return List.of();
    JsonNode arr=json.readTree(content.substring(a,b+1)); List<FindingDraft> out=new ArrayList<>();
    for(JsonNode n: arr){ try{ out.add(new FindingDraft(file.path(),
      n.hasNonNull("line")? n.get("line").asInt(): null,
      Enums.Severity.valueOf(n.get("severity").asText("WARNING").toUpperCase()),
      Enums.Category.valueOf(n.get("category").asText("CORRECTNESS").toUpperCase()),
      n.get("message").asText(), n.hasNonNull("suggestedFix")? n.get("suggestedFix").asText(): null, null));
      }catch(Exception ignored){} }
    return out; }
}
