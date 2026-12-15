"use client";

import { Coffee } from "lucide-react";

export const GITHUB_PROFILE_URL = "https://github.com/BenedichtusRW";
export const SOCIABUZZ_SUPPORT_URL = "https://sociabuzz.com/benedichtus";

export default function SupportFooter() {
  return (
    <footer
      className="mt-8 border-t pt-5 pb-4 text-center text-xs"
      style={{
        borderColor: "var(--border-subtle)",
        color: "var(--text-faint)",
      }}
    >
      <p className="leading-relaxed">
        UraiNada · Gratis &amp; Tanpa Login · Pemisah Vokal AI &amp; Pemutar Efek Audio
      </p>
      <p className="mt-1.5 flex flex-wrap items-center justify-center gap-x-2 gap-y-1">
        <span>
          Built by{" "}
          <a
            href={GITHUB_PROFILE_URL}
            target="_blank"
            rel="noopener noreferrer"
            className="font-bold underline-offset-4 transition hover:underline"
            style={{ color: "var(--text-main)" }}
          >
            ben_dev
          </a>
        </span>
        <span aria-hidden="true">·</span>
        <a
          href={SOCIABUZZ_SUPPORT_URL}
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex items-center gap-1.5 font-bold underline-offset-4 transition hover:underline"
          style={{ color: "var(--accent)" }}
        >
          <Coffee className="h-3.5 w-3.5" />
          <span>Dukung Server AI / VPS</span>
        </a>
      </p>
    </footer>
  );
}
