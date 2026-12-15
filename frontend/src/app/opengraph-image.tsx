import { ImageResponse } from "next/og";

export const runtime = "edge";
export const alt = "UraiNada — Pemisah Vokal & Musik AI Gratis (2, 4, 6 Track) + Slowed Reverb";
export const size = { width: 1200, height: 630 };
export const contentType = "image/png";

export default function OpenGraphImage() {
  return new ImageResponse(
    (
      <div
        style={{
          width: "100%",
          height: "100%",
          display: "flex",
          flexDirection: "column",
          alignItems: "center",
          justifyContent: "center",
          gap: "32px",
          backgroundColor: "#0e0f12",
          color: "#f4f5f7",
          fontFamily: "sans-serif",
        }}
      >
        {/* Pure splash-screen signature: permanent D1 Obsidian-Gold icon only */}
        <svg width="248" height="248" viewBox="0 0 32 32" fill="none">
          <rect width="32" height="32" rx="8" fill="#18181B" />
          <rect
            x="0.5"
            y="0.5"
            width="31"
            height="31"
            rx="7.5"
            stroke="rgba(255,255,255,0.14)"
            strokeWidth="1"
          />
          <path
            d="M 6 9.5 V 17.5 C 6 22.8 9.2 24.5 11.6 24.5 C 14.1 24.5 15.2 22.2 15.6 18.2"
            stroke="#FFFFFF"
            strokeWidth="2.8"
            strokeLinecap="round"
          />
          <path
            d="M 16.4 13.8 C 16.8 9.8 17.9 7.5 20.4 7.5 C 22.8 7.5 26 9.2 26 14.5 V 22.5"
            stroke="#F59E0B"
            strokeWidth="2.8"
            strokeLinecap="round"
          />
        </svg>

        <div
          style={{
            display: "flex",
            fontSize: "92px",
            fontWeight: 800,
            letterSpacing: "-0.03em",
            lineHeight: 1,
            color: "#f4f5f7",
          }}
        >
          UraiNada
        </div>
      </div>
    ),
    { ...size }
  );
}
