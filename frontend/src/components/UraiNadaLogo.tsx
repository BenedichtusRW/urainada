interface UraiNadaLogoProps {
  className?: string;
}

/**
 * Logo kustom UraiNada ("Pita Terurai / Sound Prism"):
 * 1 aliran suara utuh dari kiri terurai menjadi 3 lapisan nada paralel ke kanan.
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
      <rect width="32" height="32" rx="8" fill="var(--accent)" />
      <path d="M5.5 16H12.5" stroke="#FFFFFF" strokeWidth="2.8" strokeLinecap="round" />
      <path
        d="M12.5 16C15.6 16 16.6 9.5 20.5 9.5H26.5"
        stroke="#FFFFFF"
        strokeWidth="2.4"
        strokeLinecap="round"
      />
      <path
        d="M12.5 16H26.5"
        stroke="#FFFFFF"
        strokeOpacity="0.9"
        strokeWidth="2.4"
        strokeLinecap="round"
      />
      <path
        d="M12.5 16C15.6 16 16.6 22.5 20.5 22.5H26.5"
        stroke="#FFFFFF"
        strokeOpacity="0.72"
        strokeWidth="2.4"
        strokeLinecap="round"
      />
      <circle cx="12.5" cy="16" r="1.9" fill="#FFFFFF" />
    </svg>
  );
}
