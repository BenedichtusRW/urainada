import { NextRequest, NextResponse } from "next/server";
import {
  checkGlobalRateLimit,
  getUpstashConfig,
  isAllowedSameSiteOrigin,
  runUpstashPipeline,
} from "@/lib/serverRateLimit";

export const runtime = "nodejs";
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

const STATS_WINDOW_SECONDS = 60;
const STATS_MAX_POSTS_PER_WINDOW = 12;

function parseCount(raw: unknown): number {
  const n = typeof raw === "number" ? raw : Number.parseInt(String(raw ?? "0"), 10);
  return Number.isFinite(n) && n >= 0 ? n : 0;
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
    const out = await runUpstashPipeline(config, [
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
  if (!isAllowedSameSiteOrigin(req)) {
    return NextResponse.json(
      { error: "Origin tidak diizinkan" },
      { status: 403, headers: { "Cache-Control": "no-store" } }
    );
  }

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

  const rl = await checkGlobalRateLimit(req, {
    bucket: "stats_post",
    limit: STATS_MAX_POSTS_PER_WINDOW,
    windowSeconds: STATS_WINDOW_SECONDS,
  });
  if (rl.limited) {
    return NextResponse.json(
      { error: "Too many requests" },
      { status: 429, headers: { "Cache-Control": "no-store" } }
    );
  }

  try {
    const targetKey = EVENT_TO_KEY[event];
    const out = await runUpstashPipeline(config, [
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
