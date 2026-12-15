import crypto from "crypto";
import { NextRequest, NextResponse } from "next/server";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

const TICKET_TTL_SECONDS = 600; // 10 menit
const ALLOWED_HOSTS = new Set([
  "urainada.bened.web.id",
  "localhost:3000",
  "127.0.0.1:3000",
]);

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

function isAllowedOrigin(req: NextRequest): boolean {
  const fetchSite = req.headers.get("sec-fetch-site");
  if (
    fetchSite &&
    fetchSite !== "same-origin" &&
    fetchSite !== "same-site" &&
    fetchSite !== "none"
  ) {
    return false;
  }

  const origin = req.headers.get("origin");
  if (origin) {
    try {
      const host = new URL(origin).host;
      if (!ALLOWED_HOSTS.has(host)) return false;
    } catch {
      return false;
    }
  }

  const referer = req.headers.get("referer");
  if (referer) {
    try {
      const host = new URL(referer).host;
      if (!ALLOWED_HOSTS.has(host)) return false;
    } catch {
      return false;
    }
  }

  return true;
}

export async function POST(req: NextRequest) {
  if (!isAllowedOrigin(req)) {
    return NextResponse.json(
      { detail: "Asal permintaan tidak diizinkan." },
      { status: 403, headers: { "Cache-Control": "no-store" } }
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
