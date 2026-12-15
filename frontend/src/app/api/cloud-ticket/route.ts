import crypto from "crypto";
import { NextRequest, NextResponse } from "next/server";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

const TICKET_TTL_SECONDS = 600; // 10 menit
const TICKET_WINDOW_MS = 10 * 60_000;
const TICKET_MAX_PER_WINDOW = 15;
const ticketBurstMap = new Map<string, number[]>();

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
    const clean = envHost?.trim().replace(/^https?:\/\//, "").replace(/\/.*$/, "");
    if (clean) hosts.add(clean);
  }
  return hosts;
}

function getTicketSecret(): string | null {
  const explicit = process.env.CLOUD_TICKET_SECRET?.trim();
  if (explicit) return explicit;
  const upstashToken = process.env.UPSTASH_REDIS_REST_TOKEN?.trim();
  if (upstashToken) {
    return crypto
      .createHash("sha256")
      .update(`urainada-cloud-ticket-v1:${upstashToken}`)
      .digest("hex");
  }
  return null;
}

function getClientIp(req: NextRequest): string {
  const realIp = req.headers.get("x-real-ip")?.trim();
  if (realIp) return realIp;
  const fwd = req.headers.get("x-forwarded-for");
  if (fwd) {
    const parts = fwd
      .split(",")
      .map((p) => p.trim())
      .filter(Boolean);
    if (parts.length > 0) return parts[0];
  }
  return "unknown";
}

function isTicketRateLimited(req: NextRequest): boolean {
  const ip = getClientIp(req);
  const now = Date.now();

  if (ticketBurstMap.size > 500) {
    for (const [k, list] of ticketBurstMap.entries()) {
      const fresh = list.filter((ts) => now - ts < TICKET_WINDOW_MS);
      if (fresh.length === 0) ticketBurstMap.delete(k);
      else ticketBurstMap.set(k, fresh);
    }
  }

  const recent = (ticketBurstMap.get(ip) ?? []).filter(
    (ts) => now - ts < TICKET_WINDOW_MS
  );
  if (recent.length >= TICKET_MAX_PER_WINDOW) {
    ticketBurstMap.set(ip, recent);
    return true;
  }
  recent.push(now);
  ticketBurstMap.set(ip, recent);
  return false;
}

function isAllowedOrigin(req: NextRequest): boolean {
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

  // Block headerless scripted requests (e.g. plain curl/python without browser Origin/Referer)
  return hasValidProvenance;
}

export async function POST(req: NextRequest) {
  if (!isAllowedOrigin(req)) {
    return NextResponse.json(
      { detail: "Asal permintaan tidak diizinkan." },
      { status: 403, headers: { "Cache-Control": "no-store" } }
    );
  }

  if (isTicketRateLimited(req)) {
    return NextResponse.json(
      { detail: "Terlalu banyak permintaan tiket akses. Coba lagi sebentar." },
      { status: 429, headers: { "Cache-Control": "no-store" } }
    );
  }

  const secret = getTicketSecret();
  if (!secret) {
    return NextResponse.json(
      { detail: "Kunci layanan cloud belum dikonfigurasi." },
      { status: 503, headers: { "Cache-Control": "no-store" } }
    );
  }

  const exp = Math.floor(Date.now() / 1000) + TICKET_TTL_SECONDS;
  const nonce = crypto.randomBytes(12).toString("hex");
  const payload = `v1.${exp}.${nonce}`;
  const sig = crypto.createHmac("sha256", secret).update(payload).digest("hex");

  return NextResponse.json(
    { ticket: `${payload}.${sig}`, exp },
    { headers: { "Cache-Control": "no-store" } }
  );
}
