import { DurableObject } from "cloudflare:workers";
import { type BackendEnv, forward, wake } from "./backend";
import { isFromGitHub } from "./signature";

interface Env extends BackendEnv {
  ASSETS: Fetcher;
  INBOX: DurableObjectNamespace<Inbox>;
  /** From the GitHub App made for this deployment. Without it, webhooks are refused. */
  APP_WEBHOOK_SECRET?: string;
}

interface Delivery {
  id: string;
  event: string;
  signature: string;
  body: string;
  attempt: number;
}

const MAX_ATTEMPTS = 5;
const RETRY_AFTER_MS = 60_000;
/** A stored value can hold 2 MB. Pull request events are far smaller. */
const MAX_DELIVERY_BYTES = 1_500_000;

/**
 * GitHub gives up on a webhook after 10 seconds and does not send it again, but a sleeping
 * backend needs longer than that to start. So events are stored here and handed over after.
 */
export class Inbox extends DurableObject<Env> {
  async keep(delivery: Omit<Delivery, "attempt">): Promise<void> {
    await this.ctx.storage.put(`delivery:${Date.now()}:${delivery.id}`, { ...delivery, attempt: 1 });
    await this.ctx.storage.setAlarm(Date.now());
  }

  /** Oldest first. The backend ignores a delivery ID it has already seen. */
  override async alarm(): Promise<void> {
    const waiting = await this.ctx.storage.list<Delivery>({ prefix: "delivery:" });
    if (waiting.size === 0) return;

    const awake = await wake(this.env);
    let again = false;
    for (const [key, delivery] of waiting) {
      if (awake && (await this.handOver(delivery))) {
        await this.ctx.storage.delete(key);
      } else if (delivery.attempt >= MAX_ATTEMPTS) {
        console.error(`Webhook ${delivery.id} dropped after ${MAX_ATTEMPTS} attempts`);
        await this.ctx.storage.delete(key);
      } else {
        await this.ctx.storage.put(key, { ...delivery, attempt: delivery.attempt + 1 });
        again = true;
      }
    }
    // Keep an alarm that a newer event has set in the meantime
    if (again && (await this.ctx.storage.getAlarm()) === null) {
      await this.ctx.storage.setAlarm(Date.now() + RETRY_AFTER_MS);
    }
  }

  private async handOver(delivery: Delivery): Promise<boolean> {
    try {
      const response = await fetch(new URL("/webhooks/github", this.env.BACKEND_URL), {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "X-GitHub-Event": delivery.event,
          "X-GitHub-Delivery": delivery.id,
          "X-Hub-Signature-256": delivery.signature,
        },
        body: delivery.body,
      });
      await response.body?.cancel();
      if (response.status >= 500) console.warn(`Webhook ${delivery.id}: the backend answered ${response.status}`);
      return response.status < 500;
    } catch (error) {
      console.warn(`Webhook ${delivery.id} was not handed over`, error);
      return false;
    }
  }
}

/** Unsigned requests stop here, so strangers cannot wake the backend or fill the storage. */
async function receiveWebhook(request: Request, env: Env): Promise<Response> {
  const body = await request.arrayBuffer();
  const signature = request.headers.get("X-Hub-Signature-256");
  if (!(await isFromGitHub(env.APP_WEBHOOK_SECRET, body, signature))) {
    return new Response("bad signature", { status: 401 });
  }

  const id = request.headers.get("X-GitHub-Delivery");
  const event = request.headers.get("X-GitHub-Event");
  if (!id || !event) return new Response("missing GitHub headers", { status: 400 });
  if (body.byteLength > MAX_DELIVERY_BYTES) return new Response("too large", { status: 413 });

  await env.INBOX.getByName("github").keep({
    id,
    event,
    signature: signature!,
    body: new TextDecoder().decode(body),
  });
  return new Response("queued", { status: 202 });
}

/** The free version: the website is served here, and the Java backend runs on Render. */
export default {
  async fetch(request, env): Promise<Response> {
    const { pathname } = new URL(request.url);
    if (pathname === "/webhooks/github" && request.method === "POST") {
      return receiveWebhook(request, env);
    }
    if (pathname.startsWith("/api/") || pathname.startsWith("/auth/")) {
      return forward(request, env);
    }
    return env.ASSETS.fetch(request);
  },
} satisfies ExportedHandler<Env>;
