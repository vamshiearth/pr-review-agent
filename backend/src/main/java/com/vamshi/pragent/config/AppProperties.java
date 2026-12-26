package com.vamshi.pragent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "pragent")
public record AppProperties(Github github, Llm llm, Review review, Oauth oauth, Dashboard dashboard) {
  public record Github(String appId, String privateKeyPem, String webhookSecret, String apiBase, String installUrl) {
    public boolean appConfigured() { return present(appId) && present(privateKeyPem); }
  }

  public record Llm(String apiKey, String baseUrl, String model) {
    public boolean configured() { return present(apiKey); }
  }

  /**
   * @param maxFileChars   a longer patch is cut before the AI sees it
   * @param maxFiles       files read per review
   * @param maxGroupFiles  files per AI request
   * @param maxGroupChars  characters of patch per AI request
   * @param maxAiMinutes   after this, the fixed checks take the files that are left
   * @param maxComments    inline comments per review. GitHub times out on many more.
   */
  public record Review(@DefaultValue("12000") int maxFileChars, @DefaultValue("50") int maxFiles,
                       @DefaultValue("10") int maxGroupFiles, @DefaultValue("30000") int maxGroupChars,
                       @DefaultValue("6") int maxAiMinutes, @DefaultValue("25") int maxComments) {}

  public record Oauth(String clientId, String clientSecret, String apiBase, String frontendUrl) {
    public boolean configured() { return present(clientId) && present(clientSecret); }
  }

  /** Visitors who are not signed in see the public repositories of this GitHub login. */
  public record Dashboard(@DefaultValue("vamshiearth") String ownerLogin) {}

  private static boolean present(String value) { return value != null && !value.isBlank(); }
}
