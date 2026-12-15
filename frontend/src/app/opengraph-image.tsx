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
          backgroundColor: "#f5f4ef",
          color: "#181816",
          fontFamily: "sans-serif",
        }}
      >
        {/* Top brand strip */}
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
          <div style={{ display: "flex", alignItems: "center", gap: "18px" }}>
            <div
              style={{
                width: "60px",
                height: "60px",
                borderRadius: "18px",
                backgroundColor: "#df4a26",
                display: "flex",
                alignItems: "center",
                justifyContent: "center",
                gap: "5px",
                padding: "12px",
              }}
            >
              {[18, 34, 24, 36, 16].map((h, i) => (
                <div
                  key={i}
                  style={{
                    width: "5px",
                    height: `${h}px`,
                    borderRadius: "99px",
                    backgroundColor: "#ffffff",
                  }}
                />
              ))}
            </div>
            <div style={{ display: "flex", flexDirection: "column" }}>
              <span style={{ fontSize: "34px", fontWeight: 800, letterSpacing: "-0.03em" }}>
                UraiNada
              </span>
              <span style={{ fontSize: "18px", color: "#57554e" }}>urainada.bened.web.id</span>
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
              border: "2px solid #e2dfd7",
              fontSize: "18px",
              fontWeight: 700,
              color: "#181816",
            }}
          >
            Gratis · Tanpa Login · 2 / 4 / 6 Track
          </div>
        </div>

        {/* Center headline + stylized waveform */}
        <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: "40px" }}>
          <div style={{ display: "flex", flexDirection: "column", maxWidth: "740px" }}>
            <div
              style={{
                fontSize: "54px",
                fontWeight: 900,
                lineHeight: 1.12,
                letterSpacing: "-0.03em",
                color: "#181816",
              }}
            >
              Pemisah Vokal &amp; Musik AI Kualitas Studio di Browser
            </div>
            <div style={{ marginTop: "20px", fontSize: "24px", color: "#57554e", lineHeight: 1.4 }}>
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
              border: "2px solid #e2dfd7",
            }}
          >
            {bars.map((h, i) => (
              <div
                key={i}
                style={{
                  width: "12px",
                  height: `${h}px`,
                  borderRadius: "99px",
                  backgroundColor: i === 2 || i === 4 || i === 7 ? "#df4a26" : "#181816",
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
                  backgroundColor: "#eceae3",
                  color: "#181816",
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
