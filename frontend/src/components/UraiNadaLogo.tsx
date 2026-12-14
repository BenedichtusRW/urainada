interface UraiNadaLogoProps {
  className?: string;
}

/**
 * Logo kustom UraiNada:
 * Gelombang audio geometris 5-bar yang terurai bersih menjadi lapisan atas (vokal)
 * dan lapisan bawah (instrumen) dengan celah pemisah di tengah.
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
      <rect x="6" y="11.5" width="2.8" height="5" rx="1.4" fill="#FFFFFF" />
      <rect x="10.3" y="8" width="2.8" height="7.5" rx="1.4" fill="#FFFFFF" />
      <rect x="14.6" y="6" width="2.8" height="8.5" rx="1.4" fill="#FFFFFF" />
      <rect x="18.9" y="9" width="2.8" height="6.5" rx="1.4" fill="#FFFFFF" />
      <rect x="23.2" y="12" width="2.8" height="4.5" rx="1.4" fill="#FFFFFF" />
      <rect x="6" y="19" width="2.8" height="4.5" rx="1.4" fill="#FFFFFF" fillOpacity="0.52" />
      <rect x="10.3" y="18" width="2.8" height="6.5" rx="1.4" fill="#FFFFFF" fillOpacity="0.52" />
      <rect x="14.6" y="17" width="2.8" height="8.5" rx="1.4" fill="#FFFFFF" fillOpacity="0.52" />
      <rect x="18.9" y="18" width="2.8" height="6" rx="1.4" fill="#FFFFFF" fillOpacity="0.52" />
      <rect x="23.2" y="19" width="2.8" height="4" rx="1.4" fill="#FFFFFF" fillOpacity="0.52" />
    </svg>
  );
}
