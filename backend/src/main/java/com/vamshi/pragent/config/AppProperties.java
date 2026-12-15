package com.vamshi.pragent.config;
import org.springframework.boot.context.properties.ConfigurationProperties;
@ConfigurationProperties(prefix="pragent")
public record AppProperties(Github github, Llm llm, Embedding embedding, Review review, Oauth oauth, Dashboard dashboard) {
  public record Github(String appId, String privateKeyPem, String webhookSecret, String apiBase) {
    public boolean appConfigured(){ return appId!=null && !appId.isBlank() && privateKeyPem!=null && !privateKeyPem.isBlank(); } }
  public record Llm(String apiKey, String baseUrl, String model) {
    public boolean configured(){ return apiKey!=null && !apiKey.isBlank(); } }
  public record Embedding(boolean enabled, String model) {}
  public record Review(int maxFileChars, int maxFiles) {}
  public record Oauth(String clientId, String clientSecret, String apiBase, String frontendUrl) {
    public boolean configured(){ return clientId!=null && !clientId.isBlank() && clientSecret!=null && !clientSecret.isBlank(); } }
  /** Dashboard scoping: anonymous dashboard callers see only this GitHub
   *  login's installations (the app owner's public demo data). */
  public record Dashboard(String ownerLogin) {}
}
