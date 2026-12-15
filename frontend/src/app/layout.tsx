import type { Metadata } from "next";
import { Plus_Jakarta_Sans, JetBrains_Mono } from "next/font/google";
import PwaServiceWorkerRegister from "@/components/PwaServiceWorkerRegister";
import "./globals.css";

const SITE_URL = "https://urainada.bened.web.id";

const plusJakarta = Plus_Jakarta_Sans({
  subsets: ["latin"],
  variable: "--font-sans",
  display: "swap",
});

const jetbrainsMono = JetBrains_Mono({
  subsets: ["latin"],
  variable: "--font-mono",
  display: "swap",
});

const googleVerification = process.env.NEXT_PUBLIC_GOOGLE_SITE_VERIFICATION;

export const metadata: Metadata = {
  metadataBase: new URL(SITE_URL),
  title: {
    default: "UraiNada — Pemisah Vokal & Musik AI Gratis (2, 4, 6 Track) + Slowed Reverb",
    template: "%s | UraiNada",
  },
  description:
    "UraiNada (Urai Nada) adalah pemisah vokal, musik, drum, bass, gitar, dan piano AI gratis langsung di browser tanpa login. Dilengkapi Studio EQ, Reverb, Tempo & Nada, Potong Audio, serta Pemutar Playlist Slowed + Reverb dan Nightcore.",
  applicationName: "UraiNada",
  keywords: [
    "urainada",
    "urai nada",
    "nada urai",
    "pemisah vokal gratis",
    "pemisah lagu ai",
    "pemisah suara penyanyi dan musik",
    "hapus vokal lagu online",
    "buat karaoke online gratis",
    "vocal remover indonesia",
    "pisah drum bass gitar piano",
    "pemisah instrumen 6 track",
    "slowed reverb playlist online",
    "nightcore online gratis",
    "bass boost mp3 online",
    "potong audio online",
    "htdemucs online",
  ],
  authors: [{ name: "ben_dev", url: "https://github.com/BenedichtusRW" }],
  creator: "ben_dev",
  publisher: "UraiNada",
  alternates: {
    canonical: "/",
  },
  icons: {
    icon: [
      { url: "/favicon.ico", sizes: "48x48", type: "image/x-icon" },
      { url: "/icon-48.png", sizes: "48x48", type: "image/png" },
      { url: "/icon-192.png", sizes: "192x192", type: "image/png" },
    ],
    shortcut: [{ url: "/favicon.ico", sizes: "48x48" }],
    apple: [{ url: "/apple-touch-icon.png", sizes: "180x180", type: "image/png" }],
  },
  robots: {
    index: true,
    follow: true,
    googleBot: {
      index: true,
      follow: true,
      "max-image-preview": "large",
      "max-snippet": -1,
      "max-video-preview": -1,
    },
  },
  openGraph: {
    type: "website",
    locale: "id_ID",
    url: SITE_URL,
    siteName: "UraiNada",
    title: "UraiNada — Pemisah Vokal & Musik AI Gratis (2, 4, 6 Track)",
    description:
      "Pisahkan vokal, drum, bass, gitar, dan piano langsung di browser tanpa login. Lengkap dengan Studio EQ, Potong Audio, dan Pemutar Playlist Slowed + Reverb.",
  },
  twitter: {
    card: "summary_large_image",
    title: "UraiNada — Pemisah Vokal & Musik AI Gratis",
    description:
      "Urai suara penyanyi dan instrumen musik (2, 4, 6 Track) serta putar playlist Slowed + Reverb, Nightcore & Bass Boost gratis tanpa login.",
  },
  ...(googleVerification
    ? { verification: { google: googleVerification } }
    : {}),
};

const STRUCTURED_DATA = {
  "@context": "https://schema.org",
  "@graph": [
    {
      "@type": "WebSite",
      "@id": `${SITE_URL}/#website`,
      name: "UraiNada",
      alternateName: ["Urai Nada", "Nada Urai"],
      url: `${SITE_URL}/`,
      inLanguage: "id",
    },
    {
      "@type": "WebApplication",
      name: "UraiNada",
      alternateName: ["Urai Nada", "Nada Urai", "UraiNada Vocal Remover"],
      url: SITE_URL,
      sameAs: [
        "https://github.com/BenedichtusRW/urainada",
        "https://github.com/BenedichtusRW",
        "https://sociabuzz.com/benedichtus",
      ],
      applicationCategory: "MultimediaApplication",
      operatingSystem: "Web, Android, iOS, Windows, macOS",
      inLanguage: "id",
      isAccessibleForFree: true,
      offers: {
        "@type": "Offer",
        price: "0",
        priceCurrency: "IDR",
      },
      description:
        "Aplikasi web gratis untuk memisahkan vokal dan instrumen musik (2, 4, dan 6 track: Vokal, Drum, Bass, Gitar, Piano, Lainnya) dengan AI HTDemucs serta pemutar playlist efek Slowed + Reverb, Nightcore, Bass Boost, dan EQ.",
      featureList: [
        "Pemisah Vokal & Instrumen 2 Track (Karaoke & Acapella)",
        "Pemisah Band 4 Track (Vokal, Drum, Bass, Instrumen Lainnya)",
        "Pemisah Instrumen 6 Track (termasuk Gitar & Piano)",
        "Pemutar Playlist Efek Lokal (Slowed + Reverb, Nightcore, Bass Boost, Lo-Fi, Konser)",
        "Studio Equalizer 3-Band, Reverb, Tempo & Pitch, Potong & Loop A-B",
        "Ekspor MP3, WAV, dan arsip ZIP gratis tanpa login",
      ],
      author: {
        "@type": "Person",
        name: "ben_dev",
        url: "https://github.com/BenedichtusRW",
      },
    },
    {
      "@type": "FAQPage",
      mainEntity: [
        {
          "@type": "Question",
          name: "Apa itu UraiNada?",
          acceptedAnswer: {
            "@type": "Answer",
            text: "UraiNada (Urai Nada) adalah studio audio dan pemisah vokal AI gratis berbasis browser tanpa login. Kamu bisa memisahkan suara penyanyi dan instrumen lagu (2, 4, hingga 6 track), mengatur EQ, tempo, nada, memotong audio, atau memutar banyak lagu sekaligus dengan efek Slowed + Reverb.",
          },
        },
        {
          "@type": "Question",
          name: "Track instrumen apa saja yang bisa dipisahkan di UraiNada?",
          acceptedAnswer: {
            "@type": "Answer",
            text: "UraiNada mendukung 3 mode pemisahan AI HTDemucs: 2 Track (Suara Penyanyi dan Musik Karaoke), 4 Track (Vokal, Drum, Bass, Instrumen Lainnya), dan 6 Track (Vokal, Drum, Bass, Gitar, Piano, dan Instrumen Lainnya).",
          },
        },
        {
          "@type": "Question",
          name: "Apakah UraiNada gratis dan aman untuk file lagu saya?",
          acceptedAnswer: {
            "@type": "Answer",
            text: "Ya, UraiNada gratis tanpa login. Di laptop/PC pemisahan AI berjalan 100% lokal di browser tanpa mengunggah file ke server. Di HP pemisahan dibantu Cloud AI ringan agar tidak crash RAM dan file asli langsung dihapus otomatis setelah selesai.",
          },
        },
        {
          "@type": "Question",
          name: "Bagaimana cara membuat Slowed + Reverb atau Nightcore untuk banyak lagu sekaligus?",
          acceptedAnswer: {
            "@type": "Answer",
            text: "Buka tab Playlist (Pemutar Efek) di UraiNada, pilih 10 hingga 100 file audio lokal dari perangkat, lalu pilih preset Slowed + Reverb, Nightcore, Bass Boost, Lo-Fi, atau Konser. Semua lagu diputar otomatis secara lokal dan dapat diunduh satu per satu maupun sekaligus sebagai file ZIP dalam format MP3 atau WAV.",
          },
        },
      ],
    },
  ],
};

const BOOT_PREFS_SCRIPT = `(function(){var d=document.documentElement;try{var t=localStorage.getItem("urainada_theme_v2");if(t==="light"||t==="dark")d.setAttribute("data-theme",t);var p=localStorage.getItem("urainada_palette_v1");if(p==="indigo"||p==="teal"||p==="gold")d.setAttribute("data-palette",p);var q=new URLSearchParams(window.location.search).get("mode");q=q?q.toLowerCase():"";var sv=localStorage.getItem("urainada_view_v1");var v=q==="playlist"?"playlist":(q==="studio"||q==="pro")?"pro":(q==="mudah"||q==="simple")?"simple":(sv==="simple"||sv==="pro"||sv==="playlist")?sv:"simple";d.setAttribute("data-boot-view",v);if(v!=="simple"){d.setAttribute("data-boot-cloak","1");setTimeout(function(){d.removeAttribute("data-boot-cloak");},900);}}catch(e){}try{if((window.location.pathname||"/")==="/"){var red=window.matchMedia&&window.matchMedia("(prefers-reduced-motion: reduce)").matches;if(!red&&sessionStorage.getItem("urainada_intro_seen_v3")!=="1"){d.setAttribute("data-intro-pending","1");setTimeout(function(){d.removeAttribute("data-intro-pending");},2200);}}}catch(e){}})();`;

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html
      lang="id"
      data-theme="dark"
      data-palette="gold"
      suppressHydrationWarning
      className={`${plusJakarta.variable} ${jetbrainsMono.variable}`}
    >
      <head>
        <script dangerouslySetInnerHTML={{ __html: BOOT_PREFS_SCRIPT }} />
      </head>
      <body className="min-h-screen font-sans antialiased">
        <script
          type="application/ld+json"
          dangerouslySetInnerHTML={{ __html: JSON.stringify(STRUCTURED_DATA) }}
        />
        <PwaServiceWorkerRegister />
        {children}
      </body>
    </html>
  );
}
