import { ImageResponse } from "next/og";

export const runtime = "edge";
export const alt = "UraiNada — Pemisah Vokal & Musik AI Gratis (2, 4, 6 Track) + Slowed Reverb";
export const size = { width: 1200, height: 630 };
export const contentType = "image/png";

const LEFT_BARS = [42, 78, 128, 92, 164, 114, 70, 48];
const RIGHT_BARS = [48, 70, 114, 164, 92, 128, 78, 42];

export default function OpenGraphImage() {
  return new ImageResponse(
    (
      <div
        style={{
          width: "100%",
          height: "100%",
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          padding: "0 56px",
          backgroundColor: "#0e0f12",
          backgroundImage:
            "radial-gradient(circle at 50% 44%, rgba(245, 158, 11, 0.18) 0%, rgba(79, 70, 229, 0.08) 38%, rgba(14, 15, 18, 0) 68%)",
          color: "#f4f5f7",
          fontFamily: "sans-serif",
        }}
      >
        {/* Left decorative studio spectrum wing (outside 630x630 WhatsApp square crop) */}
        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: "12px",
            width: "210px",
            justifyContent: "flex-start",
            opacity: 0.45,
          }}
        >
          {LEFT_BARS.map((h, i) => (
            <div
              key={`l-${i}`}
              style={{
                width: "10px",
                height: `${h}px`,
                borderRadius: "99px",
                backgroundColor:
                  i === 2 ? "#4f46e5" : i === 4 ? "#f59e0b" : i === 6 ? "#0d9488" : "#353b47",
              }}
            />
          ))}
        </div>

        {/* Center 1:1 WhatsApp-Safe Brand Hero (fits cleanly inside 630x630 center square) */}
        <div
          style={{
            display: "flex",
            flexDirection: "column",
            alignItems: "center",
            justifyContent: "center",
            width: "560px",
            textAlign: "center",
          }}
        >
          {/* Large permanent D1 Obsidian-Gold Logo */}
          <div
            style={{
              display: "flex",
              alignItems: "center",
              justifyContent: "center",
              width: "176px",
              height: "176px",
              borderRadius: "42px",
              backgroundColor: "#18181b",
              border: "3px solid rgba(255, 255, 255, 0.16)",
              boxShadow: "0 20px 56px rgba(0, 0, 0, 0.55)",
            }}
          >
            <svg width="152" height="152" viewBox="0 0 32 32" fill="none">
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
          </div>

          <div
            style={{
              display: "flex",
              marginTop: "28px",
              fontSize: "76px",
              fontWeight: 900,
              letterSpacing: "-0.04em",
              lineHeight: 1,
              color: "#f4f5f7",
            }}
          >
            UraiNada
          </div>

          <div
            style={{
              display: "flex",
              marginTop: "16px",
              fontSize: "27px",
              fontWeight: 700,
              letterSpacing: "-0.01em",
              color: "#fbbf24",
            }}
          >
            Pemisah Vokal &amp; Musik AI
          </div>

          <div
            style={{
              display: "flex",
              alignItems: "center",
              justifyContent: "center",
              marginTop: "26px",
              padding: "11px 24px",
              borderRadius: "999px",
              backgroundColor: "#16181d",
              border: "2px solid #2a2f3a",
              fontSize: "19px",
              fontWeight: 700,
              color: "#d1d5db",
            }}
          >
            2 · 4 · 6 Track · Slowed + Reverb · Gratis
          </div>

          <div
            style={{
              display: "flex",
              marginTop: "18px",
              fontSize: "18px",
              fontWeight: 600,
              color: "#6b7280",
            }}
          >
            urainada.bened.web.id
          </div>
        </div>

        {/* Right decorative studio spectrum wing (outside 630x630 WhatsApp square crop) */}
        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: "12px",
            width: "210px",
            justifyContent: "flex-end",
            opacity: 0.45,
          }}
        >
          {RIGHT_BARS.map((h, i) => (
            <div
              key={`r-${i}`}
              style={{
                width: "10px",
                height: `${h}px`,
                borderRadius: "99px",
                backgroundColor:
                  i === 1 ? "#0d9488" : i === 3 ? "#f59e0b" : i === 5 ? "#4f46e5" : "#353b47",
              }}
            />
          ))}
        </div>
      </div>
    ),
    { ...size }
  );
}
