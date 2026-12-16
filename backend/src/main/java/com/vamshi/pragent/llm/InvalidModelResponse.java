package com.vamshi.pragent.llm;

/** Discard malformed or incomplete answers without copying provider data into errors. */
final class InvalidModelResponse extends RuntimeException {
  InvalidModelResponse() {
    super("Invalid model response");
  }
}
