const encoder = new TextEncoder();

/** Checks GitHub's X-Hub-Signature-256: an HMAC-SHA256 of the raw body. */
export async function isFromGitHub(
  secret: string | undefined,
  body: ArrayBuffer,
  signature: string | null,
): Promise<boolean> {
  const hex = signature?.match(/^sha256=([0-9a-f]{64})$/)?.[1];
  if (!secret || !hex) return false;

  const expected = Uint8Array.from(hex.match(/../g)!, (byte) => parseInt(byte, 16));
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["verify"],
  );
  // Compares in constant time
  return crypto.subtle.verify("HMAC", key, expected, body);
}
