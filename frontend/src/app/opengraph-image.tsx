import { ImageResponse } from "next/og";

export const runtime = "edge";
export const alt = "UraiNada — Pemisah Vokal & Instrumen AI Gratis (2, 4, 6 Track) + Pemutar Efek";
export const size = { width: 1200, height: 630 };
export const contentType = "image/png";

export default function OpenGraphImage() {
  const bars = [26, 54, 88, 64, 108, 76, 44, 92, 62, 34];

  return new ImageResponse(
    (
      <div
        style={{
          width: "100%",
          height: "100%",
          display: "flex",
          flexDirection: "column",
          justifyContent: "space-between",
          padding: "56px 64px",
          backgroundColor: "#f8f9fb",
          color: "#111318",
          fontFamily: "sans-serif",
        }}
      >
        {/* Top brand strip */}
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
          <div style={{ display: "flex", alignItems: "center", gap: "18px" }}>
            <svg width="64" height="64" viewBox="0 0 32 32" fill="none">
              <rect width="32" height="32" rx="8" fill="#18181B" />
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
            <div style={{ display: "flex", flexDirection: "column" }}>
              <span style={{ fontSize: "34px", fontWeight: 800, letterSpacing: "-0.03em" }}>
                UraiNada
              </span>
              <span style={{ fontSize: "18px", color: "#4b5563" }}>urainada.bened.web.id</span>
            </div>
          </div>

          <div
            style={{
              display: "flex",
              alignItems: "center",
              gap: "10px",
              padding: "10px 20px",
              borderRadius: "999px",
              backgroundColor: "#ffffff",
              border: "2px solid #e4e6eb",
              fontSize: "18px",
              fontWeight: 700,
              color: "#111318",
            }}
          >
            Gratis · Tanpa Login · 2 / 4 / 6 Track
          </div>
        </div>

        {/* Center headline + stylized spectrum waveform */}
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: "40px" }}>
          <div style={{ display: "flex", flexDirection: "column", maxWidth: "740px" }}>
            <div
              style={{
                fontSize: "54px",
                fontWeight: 900,
                lineHeight: 1.12,
                letterSpacing: "-0.03em",
                color: "#111318",
              }}
            >
              Pemisah Vokal &amp; Musik AI Kualitas Studio di Browser
            </div>
            <div style={{ marginTop: "20px", fontSize: "24px", color: "#4b5563", lineHeight: 1.4 }}>
              Pisahkan Vokal, Drum, Bass, Gitar &amp; Piano · Equalizer · Tempo &amp; Pitch · Pemutar Playlist Slowed + Reverb
            </div>
          </div>

          <div
            style={{
              display: "flex",
              alignItems: "center",
              gap: "10px",
              padding: "28px 26px",
              borderRadius: "28px",
              backgroundColor: "#ffffff",
              border: "2px solid #e4e6eb",
            }}
          >
            {bars.map((h, i) => (
              <div
                key={i}
                style={{
                  width: "12px",
                  height: `${h}px`,
                  borderRadius: "99px",
                  backgroundColor:
                    i === 2 ? "#4f46e5" : i === 4 ? "#f59e0b" : i === 7 ? "#0d9488" : "#18181b",
                }}
              />
            ))}
          </div>
        </div>

        {/* Bottom feature pills */}
        <div style={{ display: "flex", alignItems: "center", gap: "14px" }}>
          {["Karaoke & Vokal", "6 Track (Gitar & Piano)", "Slowed + Reverb Playlist", "Unduh MP3 / WAV / ZIP"].map(
            (label) => (
              <div
                key={label}
                style={{
                  padding: "10px 18px",
                  borderRadius: "14px",
                  backgroundColor: "#eceef2",
                  color: "#111318",
                  fontSize: "17px",
                  fontWeight: 700,
                }}
              >
                {label}
              </div>
            )
          )}
        </div>
      </div>
    ),
    { ...size }
  );
}
