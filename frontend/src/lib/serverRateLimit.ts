import crypto from "crypto";
import type { NextRequest } from "next/server";

export interface UpstashConfig {
  url: string;
  token: string;
}

const memoryBuckets = new Map<string, number[]>();

export function getUpstashConfig(): UpstashConfig | null {
  const url = (
    process.env.UPSTASH_REDIS_REST_URL ||
    process.env.KV_REST_API_URL ||
    ""
  )
    .trim()
    .replace(/\/+$/, "");
  const token = (
    process.env.UPSTASH_REDIS_REST_TOKEN ||
    process.env.KV_REST_API_TOKEN ||
    ""
  ).trim();
  if (!url || !token) return null;
  return { url, token };
}

export async function runUpstashPipeline(
  config: UpstashConfig,
  commands: string[][],
  timeoutMs = 2500
): Promise<Array<{ result?: unknown; error?: string }>> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(`${config.url}/pipeline`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${config.token}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify(commands),
      cache: "no-store",
      signal: controller.signal,
    });
    if (!res.ok) {
      throw new Error(`Upstash REST error (${res.status})`);
    }
    return (await res.json()) as Array<{ result?: unknown; error?: string }>;
  } finally {
    clearTimeout(timer);
  }
}

function buildAllowedHosts(): Set<string> {
  const hosts = new Set<string>([
    "urainada.bened.web.id",
    "localhost:3000",
    "127.0.0.1:3000",
  ]);
  for (const envHost of [
    process.env.VERCEL_URL,
    process.env.VERCEL_PROJECT_PRODUCTION_URL,
  ]) {
    const clean = envHost
      ?.trim()
      .replace(/^https?:\/\//, "")
      .replace(/\/.*$/, "");
    if (clean) hosts.add(clean);
  }
  return hosts;
}

/**
 * Validates that a mutating API request originates from our own web UI
 * (blocks cross-site calls and headerless scripted curl/bot requests).
 */
export function isAllowedSameSiteOrigin(req: NextRequest): boolean {
  const allowedHosts = buildAllowedHosts();

  const fetchSite = req.headers.get("sec-fetch-site");
  if (fetchSite && fetchSite !== "same-origin" && fetchSite !== "same-site") {
    return false;
  }

  let hasValidProvenance = false;

  const origin = req.headers.get("origin");
  if (origin) {
    try {
      const host = new URL(origin).host;
      if (!allowedHosts.has(host)) return false;
      hasValidProvenance = true;
    } catch {
      return false;
    }
  }

  const referer = req.headers.get("referer");
  if (referer) {
    try {
      const host = new URL(referer).host;
      if (!allowedHosts.has(host)) return false;
      hasValidProvenance = true;
    } catch {
      return false;
    }
  }

  return hasValidProvenance;
}

function getClientIpHash(req: NextRequest, bucket: string): string {
  const realIp = req.headers.get("x-real-ip")?.trim();
  const fwd = req.headers.get("x-forwarded-for");
  const ip =
    realIp ||
    (fwd
      ? fwd
          .split(",")
          .map((p) => p.trim())
          .filter(Boolean)[0] || "unknown"
      : "unknown");

  return crypto
    .createHash("sha256")
    .update(`urainada-rl-v1:${bucket}:${ip}`)
    .digest("hex")
    .slice(0, 20);
}

function checkMemoryRateLimit(
  memKey: string,
  limit: number,
  windowMs: number
): boolean {
  const now = Date.now();
  if (memoryBuckets.size > 500) {
    for (const [k, list] of memoryBuckets.entries()) {
      const fresh = list.filter((ts) => now - ts < windowMs);
      if (fresh.length === 0) memoryBuckets.delete(k);
      else memoryBuckets.set(k, fresh);
    }
  }

  const recent = (memoryBuckets.get(memKey) ?? []).filter(
    (ts) => now - ts < windowMs
  );
  if (recent.length >= limit) {
    memoryBuckets.set(memKey, recent);
    return true;
  }
  recent.push(now);
  memoryBuckets.set(memKey, recent);
  return false;
}

/**
 * Global fixed-window rate limiter backed by Upstash Redis when configured,
 * with automatic fail-safe fallback to bounded in-memory sliding window.
 */
export async function checkGlobalRateLimit(
  req: NextRequest,
  opts: { bucket: string; limit: number; windowSeconds: number }
): Promise<{ limited: boolean; store: "redis" | "memory" }> {
  const ipHash = getClientIpHash(req, opts.bucket);
  const redisKey = `urainada:rl:${opts.bucket}:${ipHash}`;
  const config = getUpstashConfig();

  if (config) {
    try {
      const out = await runUpstashPipeline(config, [
        ["INCR", redisKey],
        ["EXPIRE", redisKey, String(opts.windowSeconds), "NX"],
      ]);
      const rawCount = out[0]?.result;
      const count =
        typeof rawCount === "number"
          ? rawCount
          : Number.parseInt(String(rawCount ?? "1"), 10);

      // Compatibility fallback if Redis rejects EXPIRE ... NX
      if (out[1]?.error && count === 1) {
        await runUpstashPipeline(config, [
          ["EXPIRE", redisKey, String(opts.windowSeconds)],
        ]);
      }

      if (Number.isFinite(count) && count >= 1) {
        return { limited: count > opts.limit, store: "redis" };
      }
    } catch {
      // Fall through cleanly to bounded in-memory guard if Upstash has a brief timeout
    }
  }

  return {
    limited: checkMemoryRateLimit(
      redisKey,
      opts.limit,
      opts.windowSeconds * 1000
    ),
    store: "memory",
  };
}
