import { Container, getContainer } from "@cloudflare/containers";
import { isFromGitHub } from "./signature";

interface Env {
  API: DurableObjectNamespace<Api>;
  ASSETS: Fetcher;
  PUBLIC_URL: string;
  DB_HOST: string;
  DB_USER: string;
  DB_PASSWORD: string;
  // From the GitHub App made for this deployment. Without them the site runs, but nothing is reviewed.
  APP_ID?: string;
  APP_PRIVATE_KEY_PEM?: string;
  APP_WEBHOOK_SECRET?: string;
  APP_CLIENT_ID?: string;
  APP_CLIENT_SECRET?: string;
  // Optional. Without a key, reviews use the built-in rules.
  LLM_API_KEY?: string;
  LLM_BASE_URL?: string;
  LLM_MODEL?: string;
}

interface Delivery {
  id: string;
  event: string;
  signature: string;
  body: string;
  attempt: number;
}

/** Spring Boot opens its port only when it is ready, which takes a while on a quarter of a processor. */
const START_TIMEOUT_MS = 180_000;
const MAX_ATTEMPTS = 5;
const RETRY_AFTER_SECONDS = 60;
/** A stored value can hold 2 MB. Pull request events are far smaller. */
const MAX_DELIVERY_BYTES = 1_500_000;

/** The Java backend. It starts on the first request and stops after 20 quiet minutes. */
export class Api extends Container<Env> {
  defaultPort = 8080;
  // Reviews go on after the webhook is answered, so leave them time to finish
  sleepAfter = "20m";

  // Settings that are not secret live in the Dockerfile
  envVars = {
    DATABASE_URL: `jdbc:postgresql://${this.env.DB_HOST}:5432/postgres?sslmode=require`,
    DATABASE_USERNAME: this.env.DB_USER,
    DATABASE_PASSWORD: this.env.DB_PASSWORD,
    OAUTH_API_BASE: this.env.PUBLIC_URL,
    FRONTEND_URL: this.env.PUBLIC_URL,
    GITHUB_APP_ID: this.env.APP_ID ?? "",
    GITHUB_APP_PRIVATE_KEY_PEM: this.env.APP_PRIVATE_KEY_PEM ?? "",
    GITHUB_WEBHOOK_SECRET: this.env.APP_WEBHOOK_SECRET ?? "",
    GITHUB_OAUTH_CLIENT_ID: this.env.APP_CLIENT_ID ?? "",
    GITHUB_OAUTH_CLIENT_SECRET: this.env.APP_CLIENT_SECRET ?? "",
    LLM_API_KEY: this.env.LLM_API_KEY ?? "",
    ...(this.env.LLM_BASE_URL ? { LLM_BASE_URL: this.env.LLM_BASE_URL } : {}),
    ...(this.env.LLM_MODEL ? { LLM_MODEL: this.env.LLM_MODEL } : {}),
  };

  override async fetch(request: Request): Promise<Response> {
    try {
      await this.ready();
    } catch (error) {
      console.error("The backend did not start", error);
      return Response.json(
        { message: "The server is still starting. Please try again in a moment." },
        { status: 503, headers: { "Retry-After": "10" } },
      );
    }
    return this.containerFetch(request);
  }

  /**
   * GitHub gives up on a webhook after 10 seconds and does not send it again, but a sleeping
   * backend needs longer than that to start. So the event is stored first and handed over after.
   */
  async keep(delivery: Omit<Delivery, "attempt">): Promise<void> {
    await this.schedule(0, "handOver", { ...delivery, attempt: 1 });
  }

  /** Called by the schedule. The backend ignores a delivery ID it has already seen. */
  async handOver(delivery: Delivery): Promise<void> {
    try {
      await this.ready();
      const response = await this.containerFetch("http://api/webhooks/github", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "X-GitHub-Event": delivery.event,
          "X-GitHub-Delivery": delivery.id,
          "X-Hub-Signature-256": delivery.signature,
        },
        body: delivery.body,
      });
      if (response.status < 500) return;
      throw new Error(`The backend answered ${response.status}`);
    } catch (error) {
      if (delivery.attempt >= MAX_ATTEMPTS) {
        console.error(`Webhook ${delivery.id} dropped after ${MAX_ATTEMPTS} attempts`, error);
        return;
      }
      console.warn(`Webhook ${delivery.id} will be tried again`, error);
      await this.schedule(RETRY_AFTER_SECONDS, "handOver", {
        ...delivery,
        attempt: delivery.attempt + 1,
      });
    }
  }

  private async ready(): Promise<void> {
    const { status } = await this.getState();
    if (this.ctx.container?.running && status === "healthy") return;

    await this.startAndWaitForPorts({
      ports: this.defaultPort,
      cancellationOptions: {
        instanceGetTimeoutMS: 30_000,
        portReadyTimeoutMS: START_TIMEOUT_MS,
      },
    });
  }
}

/** Unsigned requests stop here, so strangers cannot wake the backend or fill its storage. */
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

  await getContainer(env.API).keep({
    id,
    event,
    signature: signature!,
    body: new TextDecoder().decode(body),
  });
  return new Response("queued", { status: 202 });
}

export default {
  async fetch(request, env): Promise<Response> {
    const { pathname } = new URL(request.url);
    if (pathname === "/webhooks/github" && request.method === "POST") {
      return receiveWebhook(request, env);
    }
    if (pathname.startsWith("/api/") || pathname.startsWith("/auth/")) {
      return getContainer(env.API).fetch(request);
    }
    return env.ASSETS.fetch(request);
  },
} satisfies ExportedHandler<Env>;
