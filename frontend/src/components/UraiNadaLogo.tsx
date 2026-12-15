interface UraiNadaLogoProps {
  className?: string;
}

/**
 * Logo utama permanen UraiNada (D1 — Gelombang UN Obsidian-Emas):
 * Gelombang audio sinus simetris 180 derajat yang membentuk huruf "U" (kiri putih)
 * dan "n" (kanan emas) di atas kotak obsidian gelap dengan celah pemisah di tengah.
 */
export default function UraiNadaLogo({ className = "h-8 w-8" }: UraiNadaLogoProps) {
  return (
    <svg
      xmlns="http://www.w3.org/2000/svg"
      viewBox="0 0 32 32"
      fill="none"
      className={className}
      aria-hidden="true"
    >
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
  );
}
