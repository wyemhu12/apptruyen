---
trigger: model_decision
description: Apply when creating or modifying story scrapers, selectors, HTTP/DoH, cookies, or source authentication in data/remote/.
---

# 04 — Story Scraping & Source Auth Invariants

> Detailed selector/URL reference: [docs/scraping.md](../../docs/scraping.md). Active sources: **SsTruyện** (`sstruyen.pics`, `api.sstruyen.pics`, `file.sstruyen.pics`) and **Wikidich** (`wikicv.org`).

## Scraper Architecture
- Extend `BaseScraper` (`data/remote/BaseScraper.kt`); reuse shared Hilt-injected `OkHttpClient` (`ResilientDohDns`), `fetchDocumentWithRetry`, ETag/TTL cache, `userAgent`, `crawlDelayMs`, `contentSelectors`, and `adsSelectors`. Never instantiate standalone `OkHttpClient`s.
- Register active sources in `StorySource` + `di/ScraperModule.kt` (`@IntoSet`). ViewModels remain source-agnostic.
- Separate pure HTML/JSON parsers (taking `Document`/`String`) from network fetchers so parsers are unit-tested offline.
- Use `WebViewContentLoader` (strict `isAllowedDomain`, cleanup in `finally`) only when JS rendering is required; `tangthuvien.org`/`.vn` remain blocked in `ALLOWED_DOMAINS` and `CoilImageInterceptor.BLOCKED_IMAGE_HOSTS`.

## Selectors, Resilience & Rate Limits
- **Verify Live HTML First:** Before editing selectors, inspect real HTML (`read_url_content` or `curl.exe -q -s <active-host-url> | Select-String "<pattern>"`) and record the inspection date in the plan; update `docs/scraping.md` afterward.
- Keep base URLs, URL patterns, and prioritized fallback `contentSelectors` as constants; always normalize with `ensureAbsolute()` and upgrade covers to HTTPS.
- Map all failures through sealed `ScraperException` (`NetworkException`, `HttpException`, `ParseException`, `CacheException`, `CircuitOpenException`, `LoginRequiredException`, `UnknownException`) with Vietnamese messages. Never treat empty/Cloudflare/login HTML as valid chapter content or overwrite cached chapters with blank text.
- Respect `ScraperCircuitBreaker` and per-source rate limits (e.g., sequential `15–20s` delay + fail-fast on HTTP `403`/`429`/`503` for Wikidich; bounded batch `4` for SsTruyện).

## Cookies, Auth & Offline Tests
- Keep cookies/sessions isolated in `CookieStore` / `CookieManager`; NEVER log cookies or export them into crash logs or ZIP backups. `data/remote/cookie/` and `data/remote/auth/` are always user-gated.
- Expired sessions emit `LoginRequiredException` (Vietnamese re-login prompt); never retry auth failures infinitely.
- Unit-test every scraper offline with HTML fixtures or `MockWebServer` (search, detail, chapter list, chapter content, and empty/error/login pages); never hit live sites in unit tests.
