
package com.vamshi.pragent.github;
import com.vamshi.pragent.config.AppProperties; import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component; import org.springframework.web.client.RestClient;
import java.net.http.HttpClient; import java.time.Duration; import java.util.*;
/** All GitHub REST calls go through here, authenticated with an installation token. */
@Component public class GitHubClient {
  private final AppProperties props; private final GitHubAppAuth auth;
  public GitHubClient(AppProperties p, GitHubAppAuth a){ props=p; auth=a; }
  // Shared factory with explicit timeouts (none existed before): a stuck
  // GitHub connection must fail the review fast, not pin a review thread.
  static final JdkClientHttpRequestFactory FACTORY=buildFactory();
  private static JdkClientHttpRequestFactory buildFactory(){
    var f=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    f.setReadTimeout(Duration.ofSeconds(30)); return f; }
  private RestClient client(long installationId) throws Exception {
    return RestClient.builder().baseUrl(props.github().apiBase()).requestFactory(FACTORY)
      .defaultHeader("Authorization","Bearer "+auth.installationToken(installationId))
      .defaultHeader("Accept","application/vnd.github+json").build(); }
  public String fetchDiff(long inst, String repo, int pr) throws Exception {
    return client(inst).get().uri("/repos/"+repo+"/pulls/"+pr).header("Accept","application/vnd.github.diff").retrieve().body(String.class); }
  @SuppressWarnings("unchecked") public Map<String,Object> fetchPr(long inst,String repo,int pr) throws Exception {
    return client(inst).get().uri("/repos/"+repo+"/pulls/"+pr).retrieve().body(Map.class); }
  /** File contents at a ref; returns null when absent (e.g. no .pr-agent.yaml). */
  public String fetchFileContent(long inst,String repo,String path,String ref){
    try{ Map<?,?> res=client(inst).get().uri("/repos/"+repo+"/contents/"+path+"?ref="+ref).retrieve().body(Map.class);
      String b64=((String)res.get("content")).replace("\n","");
      return new String(Base64.getDecoder().decode(b64)); }catch(Exception e){ return null; } }
  @SuppressWarnings("unchecked") public List<Map<String,Object>> listRepoFiles(long inst,String repo,String ref) throws Exception {
    Map<String,Object> tree=client(inst).get().uri("/repos/"+repo+"/git/trees/"+ref+"?recursive=1").retrieve().body(Map.class);
    return (List<Map<String,Object>>) tree.getOrDefault("tree", List.of()); }
  /** Id of the review on this pull request whose body contains the marker, or null. */
  @SuppressWarnings("unchecked")
  public Long findReview(long inst,String repo,int pr,String marker) throws Exception {
    var http=client(inst);
    for(int page=1;;page++){
      List<Map<String,Object>> reviews=http.get().uri("/repos/"+repo+"/pulls/"+pr+"/reviews?per_page=100&page="+page).retrieve().body(List.class);
      if(reviews==null) return null;
      for(var r:reviews) if(r.get("body") instanceof String text && text.contains(marker)) return ((Number)r.get("id")).longValue();
      if(reviews.size()<100) return null; } }
  /** Posts ONE review: inline comments anchored to (path, line) in the diff,
   *  plus the summary in the review body. Returns the GitHub review id. */
  @SuppressWarnings("unchecked")
  public Long postReview(long inst,String repo,int pr,String headSha,String summaryBody,List<Map<String,Object>> comments) throws Exception {
    Map<String,Object> body=new HashMap<>(Map.of("commit_id",headSha,"body",summaryBody,"event","COMMENT"));
    if(!comments.isEmpty()) body.put("comments",comments);
    Map<String,Object> res=client(inst).post().uri("/repos/"+repo+"/pulls/"+pr+"/reviews").body(body).retrieve().body(Map.class);
    return ((Number)res.get("id")).longValue(); }
}
