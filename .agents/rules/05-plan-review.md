---
trigger: always_on
description: Plan-Review-Revise loop, Strict Code Freeze, Zero-Self-Execution, Plan Scope Guard, Independent Critic Pass, and Severity Rubric.
---

# 05 — Plan–Review–Revise Governance

## Mandatory Workflow
1. **Strict Code Freeze:** Before `[PLAN_APPROVED]`, only `docs/**/*.md`, Antigravity brain artifacts (`~/.gemini/antigravity/brain`), and Fast-Track pure UI/strings edits (`<= 40` lines, single-match, excluding `*ViewModel.kt`/`*State*.kt`/`*Intent*.kt` and side-effect tokens) may be modified.
2. **Zero-Self-Execution:** The main orchestrator does NOT write plans on the main thread and NEVER self-approves. `@planner` authors/updates `docs/plans/YYYY-MM-DD-<task>-implementation-plan.md`; `@reviewer` audits independently and appends `### Audit Run [N]`. Trivial edits (typo, single string, docs-only, pure Q&A) skip planning.
3. **Plan Scope & Immutability Guard:** Unlock requires zero blocking plans across `docs/plans/` and an active plan with dual approval (`Status: Approved` + final line `[PLAN_APPROVED]`; `In Progress` never unlocks). After approval, only declared non-sensitive bullet files under `## Technical Plan` unlock, and the plan body locks (`[APPROVED_PLAN_LOCKED]`). On completion, change ONLY the status header line to `Completed` (1 chunk) to re-freeze.
4. **Always-Gated Sensitive Paths:** Secrets (`deny`), `.gemini/**` outside `ARTIFACT_ROOT` (`deny`), Room DB/schemas/migrations, `AndroidManifest.xml`, `network_security_config`/`backup_rules`/`data_extraction_rules`, `data/remote/(cookie|auth)/`, Gradle/CI/ProGuard/lint configs, all test files (with Test Integrity signals), `.agents/**`, `scripts/*.mjs`, and `AGENTS.md` ALWAYS require User approval.
5. **Independent Critic Pass:** Whenever `node scripts/verify-plan.mjs <plan>` outputs `CRITIC_REQUIRED yes`:
   - Primary `@reviewer` sets `- **Status**: Awaiting Critic` and concludes `[AWAITING_CRITIC]`.
   - Orchestrator dispatches a **brand-new `@reviewer` subagent** (zero shared history) in Critic Mode. Only `CRITIC_VERDICT: AGREE` (appended after `[AWAITING_CRITIC]`) permits upgrading header to `Approved` + `[PLAN_APPROVED]` (confirmed once by User via `PreToolUse` hook).
6. **Severity Rubric & Circuit Breaker:** `[BLOCKER]` and `[MAJOR]` block approval (`[CHANGES_REQUESTED]`); `[MINOR]` is advisory. Maximum **10 review rounds** before escalating to User. Present `[NEEDS_PRODUCT_DECISION]` to User AFTER `[PLAN_APPROVED]`.
