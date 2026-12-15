import crypto from "crypto";
import { NextRequest, NextResponse } from "next/server";
import {
  checkGlobalRateLimit,
  isAllowedSameSiteOrigin,
} from "@/lib/serverRateLimit";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

const TICKET_TTL_SECONDS = 600; // 10 menit
const TICKET_WINDOW_SECONDS = 600;
const TICKET_MAX_PER_WINDOW = 15;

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

export async function POST(req: NextRequest) {
  if (!isAllowedSameSiteOrigin(req)) {
    return NextResponse.json(
      { detail: "Asal permintaan tidak diizinkan." },
      { status: 403, headers: { "Cache-Control": "no-store" } }
    );
  }

  const rl = await checkGlobalRateLimit(req, {
    bucket: "cloud_ticket",
    limit: TICKET_MAX_PER_WINDOW,
    windowSeconds: TICKET_WINDOW_SECONDS,
  });
  if (rl.limited) {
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
