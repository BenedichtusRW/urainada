import { NextRequest, NextResponse } from "next/server";

export const dynamic = "force-dynamic";

const REDIS_KEYS = {
  views: "urainada:stats:views",
  separations: "urainada:stats:separations",
  exports: "urainada:stats:exports",
} as const;

type StatEvent = "view" | "separate" | "export";

const EVENT_TO_KEY: Record<StatEvent, string> = {
  view: REDIS_KEYS.views,
  separate: REDIS_KEYS.separations,
  export: REDIS_KEYS.exports,
};

// Lightweight warm-instance burst guard (prevents scripted counter flooding)
const ipBurstMap = new Map<string, number[]>();
const BURST_WINDOW_MS = 60_000;
const BURST_MAX_POSTS = 30;

function getUpstashConfig(): { url: string; token: string } | null {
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

function parseCount(raw: unknown): number {
  const n = typeof raw === "number" ? raw : Number.parseInt(String(raw ?? "0"), 10);
  return Number.isFinite(n) && n >= 0 ? n : 0;
}

async function runPipeline(
  config: { url: string; token: string },
  commands: string[][]
): Promise<Array<{ result?: unknown; error?: string }>> {
  const res = await fetch(`${config.url}/pipeline`, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${config.token}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify(commands),
    cache: "no-store",
  });

  if (!res.ok) {
    throw new Error(`Upstash REST error (${res.status})`);
  }
  return (await res.json()) as Array<{ result?: unknown; error?: string }>;
}

function isRateLimited(req: NextRequest): boolean {
  const fwd = req.headers.get("x-forwarded-for");
  const ip = fwd ? fwd.split(",")[0].trim() : "unknown";
  const now = Date.now();
  const recent = (ipBurstMap.get(ip) ?? []).filter((ts) => now - ts < BURST_WINDOW_MS);
  if (recent.length >= BURST_MAX_POSTS) {
    ipBurstMap.set(ip, recent);
    return true;
  }
  recent.push(now);
  ipBurstMap.set(ip, recent);
  return false;
}

export async function GET() {
  const config = getUpstashConfig();
  if (!config) {
    return NextResponse.json(
      { configured: false, views: 0, separations: 0, exports: 0 },
      { headers: { "Cache-Control": "no-store" } }
    );
  }

  try {
    const out = await runPipeline(config, [
      ["MGET", REDIS_KEYS.views, REDIS_KEYS.separations, REDIS_KEYS.exports],
    ]);
    const vals = Array.isArray(out[0]?.result) ? out[0].result : [0, 0, 0];
    return NextResponse.json(
      {
        configured: true,
        views: parseCount(vals[0]),
        separations: parseCount(vals[1]),
        exports: parseCount(vals[2]),
      },
      { headers: { "Cache-Control": "no-store" } }
    );
  } catch {
    return NextResponse.json(
      { configured: false, views: 0, separations: 0, exports: 0 },
      { headers: { "Cache-Control": "no-store" } }
    );
  }
}

export async function POST(req: NextRequest) {
  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return NextResponse.json({ error: "Invalid JSON body" }, { status: 400 });
  }

  const event = (body as { event?: unknown })?.event;
  if (event !== "view" && event !== "separate" && event !== "export") {
    return NextResponse.json({ error: "Invalid event type" }, { status: 400 });
  }

  const config = getUpstashConfig();
  if (!config) {
    return NextResponse.json(
      { configured: false, views: 0, separations: 0, exports: 0 },
      { headers: { "Cache-Control": "no-store" } }
    );
  }

  if (isRateLimited(req)) {
    return NextResponse.json({ error: "Too many requests" }, { status: 429 });
  }

  try {
    const targetKey = EVENT_TO_KEY[event];
    const out = await runPipeline(config, [
      ["INCR", targetKey],
      ["MGET", REDIS_KEYS.views, REDIS_KEYS.separations, REDIS_KEYS.exports],
    ]);
    const vals = Array.isArray(out[1]?.result) ? out[1].result : [0, 0, 0];
    return NextResponse.json(
      {
        configured: true,
        views: parseCount(vals[0]),
        separations: parseCount(vals[1]),
        exports: parseCount(vals[2]),
      },
      { headers: { "Cache-Control": "no-store" } }
    );
  } catch {
    return NextResponse.json(
      { configured: false, views: 0, separations: 0, exports: 0 },
      { headers: { "Cache-Control": "no-store" } }
    );
  }
}
