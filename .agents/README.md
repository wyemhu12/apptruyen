# AppTruyen Multi-Agent Governance Hub (`.agents/`) — V3.1

Trung tâm điều hành hệ thống đa tác tử của **AppTruyen** (`com.personal.apptruyen`) theo chuẩn **Governance V3.1** (Google Antigravity 2.0, Orchestrator `Gemini 4 Neon`, Ask-Once Plan Approval Gate).

## 1. Kiến Trúc Phối Hợp Đa Tác Tử (Risk-Tier Workflow)

- **Tier 0 (Fast-Track)**: Direct `edit_file` (`<= 60` lines, pure `strings.xml`, `ui/theme/*.kt`, `ui/components/*.kt`, zero side-effects).
- **Tier 1 (Standard)**: Native Plan Mode (`exit_plan_mode`), plan in `docs/plans/active/`, 1-click user `force_ask`.
- **Tier 2 (High-Risk)**: `AndroidManifest.xml`, `AppDatabase`/Migrations, `cookie/`/`auth/`, `BaseScraper`/`ScraperModule`, `TtsService`, `DownloadService`, `BackupRepository`, `.agents/**`, `**/AGENTS.md` -> `@planner` <-> `@reviewer` (max 10 vòng) -> fresh Independent Critic (`CRITIC_VERDICT: AGREE` + `[PLAN_APPROVED]`) -> 1-click V3.1 Ask-Once `force_ask` -> Executor (`Hydrogen`).
- **`@qa`**: Chỉ chạy On-Demand khi User gọi `@qa`.

## 2. Quy Tắc & Hierarchical `AGENTS.md`

- **Static Prefix `always_on` (`<= 6,000` chars, `0` GFM tables)**:
  - [rules/00-core.md](rules/00-core.md) (`<= 2,500` chars)
  - [rules/01-workflow.md](rules/01-workflow.md) (`<= 3,500` chars)
- **On-Demand (`model_decision`)**: [rules/02-scraping.md](rules/02-scraping.md), [rules/03-vietnamese-ui.md](rules/03-vietnamese-ui.md)
- **Hierarchical `AGENTS.md` (`<= 24,000` bytes/file)**:
  - [AGENTS.md](../AGENTS.md) (Root)
  - [ui/AGENTS.md](../app/src/main/java/com/personal/apptruyen/ui/AGENTS.md)
  - [data/AGENTS.md](../app/src/main/java/com/personal/apptruyen/data/AGENTS.md)
  - [tts/AGENTS.md](../app/src/main/java/com/personal/apptruyen/tts/AGENTS.md)
- **Subagents (`model: inherit`)**: [planner](agents/planner/agent.md), [reviewer](agents/reviewer/agent.md) (`<= 3,800` chars), [qa](agents/qa/agent.md).
- **Skills**: [skills/README.md](skills/README.md) (`apptruyen-*` + 19 Android skills untouched).

## 3. Hooks 4 Sự Kiện ([hooks.json](hooks.json))

- **`PreToolUse`** (`scripts/code-freeze-guard.js`, `guard-paths.js`, `plan-scope.js`, `command-policy.js`, `mcp-policy.js`): **V3.1 Ask-Once on Plan Approval** — `deny` (secrets `keystore*`/`local.properties`/`.env*`/`google-services.json`, `.ssh`, `.git`, `.gemini`) > `force_ask` (MCP rủi ro, duyệt plan liệt kê trước các file guarded, file guarded chưa khai báo, test weakening) > `allow` (sau khi duyệt plan 1 lần, mọi file declared kể cả guarded đều tự động `allow`).
- **`SessionStart`** (`scripts/hooks/session-start.js`): Tóm tắt `<= 5` dòng plan mở trong `docs/plans/active/` (+ stale `> 3d`).
- **`PostToolUse`** (`scripts/hooks/post-tool-use.js`, `verify-state.js`): Theo dõi `app/src/main/**` ngoài repo + Kotlin Fast Sensors (`DLP_SECRET`, `NO_DOUBLE_BANG`, `NO_GLOBAL_SCOPE`, `NO_RUN_BLOCKING`).
- **`Stop`** (`scripts/hooks/stop-gate.js`): Nhắc chạy Gradle verify tối đa 1 lần mỗi đợt sửa (`TTL 30m`).
