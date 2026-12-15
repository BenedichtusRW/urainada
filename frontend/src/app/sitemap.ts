import type { MetadataRoute } from "next";

const SITE_URL = "https://urainada.bened.web.id";

export default function sitemap(): MetadataRoute.Sitemap {
  return [
    {
      url: SITE_URL,
      lastModified: new Date(),
      changeFrequency: "weekly",
      priority: 1,
    },
  ];
}
