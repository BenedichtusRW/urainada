import type { ReactNode } from "react";
import Link from "next/link";
import { ArrowRight } from "lucide-react";
import UraiNadaLogo from "@/components/UraiNadaLogo";
import SupportFooter from "@/components/SupportFooter";

const SITE_URL = "https://urainada.bened.web.id";

interface SeoSubpageShellProps {
  activePath: "/pemisah-vokal" | "/slowed-reverb" | "/tentang";
  breadcrumbLabel: string;
  ctaHref: string;
  ctaLabel: string;
  children: ReactNode;
}

const NAV_LINKS = [
  { href: "/pemisah-vokal" as const, label: "Pemisah Vokal" },
  { href: "/slowed-reverb" as const, label: "Slowed + Reverb" },
  { href: "/tentang" as const, label: "Tentang" },
];

export default function SeoSubpageShell({
  activePath,
  breadcrumbLabel,
  ctaHref,
  ctaLabel,
  children,
}: SeoSubpageShellProps) {
  const breadcrumbJsonLd = {
    "@context": "https://schema.org",
    "@type": "BreadcrumbList",
    itemListElement: [
      {
        "@type": "ListItem",
        position: 1,
        name: "UraiNada",
        item: `${SITE_URL}/`,
      },
      {
        "@type": "ListItem",
        position: 2,
        name: breadcrumbLabel,
        item: `${SITE_URL}${activePath}`,
      },
    ],
  };

  return (
    <div
      className="flex min-h-screen flex-col"
      style={{ backgroundColor: "var(--bg-app)", color: "var(--text-main)" }}
    >
      <script
        type="application/ld+json"
        dangerouslySetInnerHTML={{ __html: JSON.stringify(breadcrumbJsonLd) }}
      />

      <header
        className="sticky top-0 z-30 border-b backdrop-blur-md"
        style={{
          backgroundColor: "var(--bg-panel)",
          borderColor: "var(--border-subtle)",
        }}
      >
        <div className="mx-auto flex h-14 w-full max-w-5xl items-center justify-between gap-3 px-4 sm:px-6">
          <div className="flex items-center gap-4">
            <Link href="/" className="flex items-center gap-2 transition hover:opacity-90">
              <UraiNadaLogo className="h-8 w-8 shrink-0" />
              <span className="text-base font-extrabold tracking-tight">UraiNada</span>
            </Link>
            <nav aria-label="Navigasi Halaman" className="hidden items-center gap-1 sm:flex">
              {NAV_LINKS.map((item) => {
                const active = item.href === activePath;
                return (
                  <Link
                    key={item.href}
                    href={item.href}
                    className="rounded-lg px-2.5 py-1.5 text-xs font-bold transition hover:opacity-90"
                    style={{
                      backgroundColor: active ? "var(--accent-soft)" : "transparent",
                      color: active ? "var(--accent-text)" : "var(--text-muted)",
                    }}
                  >
                    {item.label}
                  </Link>
                );
              })}
            </nav>
          </div>

          <Link
            href={ctaHref}
            className="inline-flex items-center gap-1.5 rounded-xl px-3.5 py-2 text-xs font-bold text-white transition hover:opacity-90"
            style={{ backgroundColor: "var(--accent)" }}
          >
            <span>{ctaLabel}</span>
            <ArrowRight className="h-3.5 w-3.5" />
          </Link>
        </div>
      </header>

      <main className="mx-auto w-full max-w-5xl flex-1 space-y-8 px-4 py-8 sm:px-6 sm:py-12">
        <nav aria-label="Breadcrumb" className="flex items-center gap-2 text-xs" style={{ color: "var(--text-muted)" }}>
          <Link href="/" className="font-semibold hover:underline">
            Beranda
          </Link>
          <span aria-hidden="true">/</span>
          <span className="font-bold" style={{ color: "var(--text-main)" }}>
            {breadcrumbLabel}
          </span>
        </nav>

        {children}

        <SupportFooter />
      </main>
    </div>
  );
}
