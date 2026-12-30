# Plan: Adopt Animation Review Skill & Audit/QA Governance Learnings

- **Status**: Ready for Review
- **Revision**: 1
- **Date**: 2026-12-30
- **Author**: Technical Planner ([PLANNER_MODEL: Gemini 4 Neon (XHigh)])
- **Risk Tier**: Tier 2 — High-Risk (modifies `.agents/**` and `ui/AGENTS.md`)

## Goal

Persist the user-accepted `/learn` proposal (Phương án A, adapted from the Vikini *UI Button And Frame Transitions Audit* conversation into AppTruyen's Jetpack Compose / Material 3 UI and audit governance) without consuming any `always_on` rule budget:

1. **New Compose Motion Review Skill** (`.agents/skills/apptruyen-review-animations/SKILL.md`): Codify 10 non-negotiable Jetpack Compose / Material 3 animation standards (Emil Kowalski's motion craft bar, GPU draw-phase performance via `Modifier.graphicsLayer`, `FadeInListItem` + `rememberBoundedAnimatedKeys()` lazy list safety, cached exit lifecycle, and `Settings.Global.ANIMATOR_DURATION_SCALE` reduced-motion semantics) with a mandatory `Before | After | Why` findings table, impact tiers, and explicit `BLOCK` / `APPROVE` verdict.
2. **Scoped UI Contract Upgrade** (`app/src/main/java/com/personal/apptruyen/ui/AGENTS.md`): Replace the single generic `Reduced Motion` bullet with a concrete `Motion, Transitions & Reduced Motion` standard linking to `.agents/skills/apptruyen-review-animations/SKILL.md`.
3. **Audit Protocol Hardening** (`.agents/skills/apptruyen-audit/SKILL.md`): Wire `.agents/skills/apptruyen-review-animations/SKILL.md` into Step 4 and add a mandatory Step 7 (**Post-Remediation Sweep & Complete QA Coverage**) requiring cross-file composable/modifier negative scans, multi-line conditional unmount scans, full caller sweeps, and prohibiting premature UI/QA skips when unit tests, Compose `@Preview` (`android preview render`), or mocked/emulator flows exist.
4. **Skill Catalog & Changelog Sync** (`.agents/skills/README.md`, `docs/changelog.md`): Register the 5th project-owned skill in `.agents/skills/README.md` (updating the count from 4 to 5 while preserving all 19 official Android skills untouched) and record the governance update under `## [Unreleased]` in `docs/changelog.md` using Vietnamese STE-lite prose.

## Out of Scope

- **Zero Kotlin runtime / UI source edits**: Do NOT modify `AnimatedEmptyState.kt`, `StoryCardPremium.kt`, `LazyScrollHelpers.kt`, `ReaderScreen.kt`, or any other `.kt` / `.xml` / Gradle file in this governance-only change. Any follow-up UI animation remediation belongs in a separate dedicated UI plan.
- **Zero edits to `always_on` rules**: Do NOT touch `.agents/rules/00-core.md` or `.agents/rules/01-workflow.md` (`5,385 / 6,000` chars); motion rules load progressively via `ui/AGENTS.md` and `.agents/skills/`.
- **Zero edits outside the AppTruyen repository**: Do NOT read, write, or synchronize files in `d:\Personal Projects\vikini` (Phương án B remains strictly outside AppTruyen's sandbox).
- **Zero edits to unrelated docs or vendor skills**: Do NOT modify the 19 official Google Android skills under `.agents/skills/`, `docs/memory/INDEX.md`, or `docs/architecture.md` (whose line 216 tree comment mentioning `4 skills nội bộ` is tracked as an optional non-blocking follow-up outside this 5-file scope).
- **Zero mutating git commands or release packaging**: Never run mutating git commands or `assembleRelease`.

## Skills Loaded & Applied

- **`.agents/rules/01-workflow.md`** — Applied Tier 2 High-Risk Zero-Self-Execution planning, governance character/byte caps (`always_on <= 6,000` chars with `0` tables, `AGENTS.md <= 24,000` bytes), V3.1 Ask-Once scope declaration, and plan closure workflow.
- **`.agents/rules/03-vietnamese-ui.md`** — Applied STE-lite documentation rules (100% natural Vietnamese for `docs/changelog.md`, active voice, canonical terms, preserved `Untouchables`, zero banned fluff words) and kept `.agents/skills/**` + `ui/AGENTS.md` in concise technical English matching existing AppTruyen contracts.
- **`app/src/main/java/com/personal/apptruyen/ui/AGENTS.md`** — Inspected live UI contract (lines 1–11) to integrate motion standards cleanly without conflicting with `ModalBottomSheet` vs `AlertDialog`, touch target, `WindowInsets`, or MVI rules.
- **`.agents/skills/apptruyen-audit/SKILL.md`** — Inspected live 7-step audit protocol (lines 1–14) to align Step 4 and insert Step 7 (renumbering reporting to Step 8) without weakening existing checks.
- **`.agents/skills/README.md`** — Inspected live skill catalog (lines 1–10) to preserve exact table structure, relative POSIX link format, and official Android skill count (`19`).
- **`docs/memory/INDEX.md` & `docs/memory/episodes/compose-ui-coroutines.md`** — Verified episodic memory for lazy list scroll jumps (`2026-12-08` `FadeInListItem` + `rememberBoundedAnimatedKeys()`) and `AnimatedVisibility` lifecycle pitfalls (`2026-10-19`) to ground Compose motion rules in AppTruyen's real failure history.

## Assumptions & Dependencies

### Grounded Evidence (`[SRC]`, `[CMD]`)

- `[SRC]` `C:\Users\ARK\.gemini\antigravity\brain\78e49ecb-ebc3-403d-b44d-22490775a339\learning_proposal.md:1-130` — Contains the user-accepted Phương án A proposal, exact Markdown content for `.agents/skills/apptruyen-review-animations/SKILL.md`, and exact target diffs for `ui/AGENTS.md`, `apptruyen-audit/SKILL.md`, and `.agents/skills/README.md`.
- `[SRC]` `scripts/verify-docs.mjs:115-128,154-210` — `collectOwnedSkillsMarkdown()` automatically discovers `.agents/skills/README.md` and every directory under `.agents/skills/` starting with `apptruyen-`, checking all relative Markdown links outside code fences for existence, POSIX forward slashes, and exact multi-segment case (`existsExactCase`).
- `[SRC]` `scripts/verify-docs.mjs:5-10,130-152` — Enforces `MAX_RULE_CHARS = 16000`, `MAX_RULE_BYTES = 24000`, `MAX_ALWAYS_ON_TOTAL = 6000`, `MAX_AGENT_CHARS = 10000`, `MAX_REVIEWER_AGENT_CHARS = 3800`, and `MAX_AGENTS_MD_BYTES = 24000` on root `AGENTS.md` (and `.agents/rules/01-workflow.md:31` / `.agents/README.md:19` apply `<= 24,000` bytes to all hierarchical `AGENTS.md` files including `ui/AGENTS.md`).
- `[SRC]` `.agents/scripts/plan-scope.js:15,20,164-198` — `CRITIC_TRIGGER_RE` matches `.agents/` paths (`CRITIC_REQUIRED yes`), and `FILE_ENTRY_RE` parses strict single-path ``- `[NEW|MODIFY|DELETE]` `<relative-path>` `` bullets under `## Technical Plan`.
- `[SRC]` `.agents/scripts/command-policy.js:369-371` — `node scripts/sync-plans-index.mjs` and `node scripts/sync-plans-index.mjs --check` are whitelisted for plan index regeneration and verification upon closure.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/AGENTS.md:9` — Currently holds only one generic sentence (`- **Reduced Motion**: Respect system animation/reduced-motion preferences (prefer opacity/fade fallback over heavy sliding or looping animations).`), leaving Compose easing, asymmetric timing, press scale, draw-phase GPU animation, and exit unmount rules unspecified.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/components/AnimatedEmptyState.kt:33-128` — Empirical evidence of live Compose motion issues motivating this governance standard: unconditional `rememberInfiniteTransition` pulse (`lines 33-53`), `scaleIn(initialScale = 0.3f, animationSpec = tween(600))` (`lines 65-72`), frame-by-frame layout mutation `Modifier.size((80 * iconScale).dp)` (`lines 75-79`), and `200ms`/`400ms` stagger delays (`lines 102-128`).
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/components/StoryCardPremium.kt:46-56,339-344` — Empirical evidence of inconsistent card press scale (`0.97f` in `StoryCardPremium` vs `0.96f` in `StoryCardGrid`), default `FastOutSlowInEasing` on `tween(150)`, and missing `ANIMATOR_DURATION_SCALE` check.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/components/LazyScrollHelpers.kt:82-120` — Live AppTruyen reference pattern (`rememberBoundedAnimatedKeys()` + `FadeInListItem` using `Modifier.graphicsLayer { alpha = alphaAnim.value }`) codified in Standard 7 of the new skill and `ui/AGENTS.md`.
- `[SRC]` `app/src/main/java/com/personal/apptruyen/ui/reader/ReaderScreen.kt:369-400` — Empirical evidence of overlay `AnimatedVisibility` panels (`TtsControlBar`, `ReaderSettingsPanel`) using symmetric default `slideInVertically` / `slideOutVertically` without asymmetric fast exit or reduced-motion handling.
- `[SRC]` `docs/changelog.md:1-25` — Confirms Keep a Changelog Vietnamese STE-lite format under `## [Unreleased]`, with the latest entry dated `2026-12-29` starting at line 9.
- `[CMD]` Baseline governance verification and file measurements:
  - `node scripts/verify-docs.mjs` -> `always_on rule chars: 5385 / 6000`, `DOCS_VERIFIED OK` (exit `0`).
  - `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js` -> `24/24 pass`, `0` fail/skip (exit `0`).
  - Skill directories under `.agents/skills/`: `23` total (`4` `apptruyen-*` + `19` official Android skills).
  - Baseline file sizes:
    - `.agents/rules/00-core.md`: `2,338` chars / `2,340` bytes (untouched)
    - `.agents/rules/01-workflow.md`: `3,047` chars / `3,061` bytes (untouched)
    - `app/src/main/java/com/personal/apptruyen/ui/AGENTS.md`: `2,782` chars / `2,796` bytes (projected `~3,650` bytes `<= 24,000` bytes)
    - `.agents/skills/apptruyen-audit/SKILL.md`: `2,316` chars / `2,334` bytes (projected `~2,890` bytes)
    - `.agents/skills/README.md`: `799` chars / `799` bytes (projected `~960` bytes)
    - `.agents/skills/apptruyen-review-animations/SKILL.md`: new (`~4,400` bytes)

### Blast-Radius Analysis

| Target File | Direct Readers / Tooling Consumers | Impact |
| :--- | :--- | :--- |
| `.agents/skills/apptruyen-review-animations/SKILL.md` | Antigravity skill discovery, `scripts/verify-docs.mjs` (`collectOwnedSkillsMarkdown`), `ui/AGENTS.md`, `apptruyen-audit/SKILL.md`, `.agents/skills/README.md` | On-demand skill only (`0` chars added to `always_on`); automatically link-checked by `verify-docs.mjs`. |
| `app/src/main/java/com/personal/apptruyen/ui/AGENTS.md` | Loaded via mandatory Pre-Work reading before editing `ui/**` (`AGENTS.md`, `01-workflow.md`) | Tightens Compose motion & reduced-motion contract; remains well below `24,000` bytes (`~3,650` bytes). |
| `.agents/skills/apptruyen-audit/SKILL.md` | Loaded during `/audit` workflows (`01-workflow.md`, `.agents/skills/README.md`) | Extends audit checklist with motion craft link, Post-Remediation Sweep, and Zero-Excuse QA Coverage; zero breaking changes to existing steps 1–6. |
| `.agents/skills/README.md` | Skill catalog index scanned by `scripts/verify-docs.mjs` | Registers 5th `apptruyen-*` skill with exact-case POSIX relative link; preserves all 19 official Android skills. |
| `docs/changelog.md` | Project changelog scanned by `scripts/verify-docs.mjs` | Appends concise Vietnamese STE-lite governance entry under `## [Unreleased]`; zero relative links added. |

## Verified Versions

No Gradle, Android, or Node dependencies are added or upgraded by this governance-only plan. Pinned workspace versions verified from source and shell:

| Tool / Dependency | Verified Version | Verification Source |
| :--- | :--- | :--- |
| Jetpack Compose BOM | `2026.05.01` | `[SRC]` `app/build.gradle.kts:114` |
| Kotlin / Compose Compiler | `2.4.21` (JVM 17) | `[SRC]` `build.gradle.kts:4-5`, `app/build.gradle.kts:64-67` |
| Navigation Compose | `2.9.8` | `[SRC]` `app/build.gradle.kts:134` |
| Android SDK | `minSdk 26` / `compileSdk 36` / `targetSdk 36` (`Settings.Global.ANIMATOR_DURATION_SCALE` API 17+) | `[SRC]` `app/build.gradle.kts:22,26-27` |
| AGP / ktlint | `9.4.1` / `14.2.0` | `[SRC]` `build.gradle.kts:3,10` |
| Node.js (Governance Scripts) | `v26.15.1` (`scripts/verify-docs.mjs`, `scripts/verify-plan.mjs`, `scripts/sync-plans-index.mjs`) | `[CMD]` `node -v` |

## Caller-First Design Sketch

### 1. `[NEW]` `.agents/skills/apptruyen-review-animations/SKILL.md`

````markdown
---
name: apptruyen-review-animations
description: Reviews Jetpack Compose animations, button feedback, and container transitions in AppTruyen against Emil Kowalski's motion craft bar, GPU draw-phase performance, and Android reduced-motion standards.
---

# AppTruyen Animation & Transition Review Protocol

Use this skill when auditing or designing Jetpack Compose transitions, button press states, bottom sheets, dialogs, reader overlays, and list animations in `app/src/main/java/com/personal/apptruyen/ui/**`.

## Operating Posture

Default to flagging; approval is earned. A transition that runs but feels sluggish, pops from `scale(0f)`/`scale(0.3f)`, cuts off its exit, animates layout bounds every frame, or ignores `ANIMATOR_DURATION_SCALE` is a regression.

## Ten Non-Negotiable Compose Motion Standards

1. **Justified & Frequency-Appropriate Motion**:
   - High-frequency interactions (reader page turns, rapid chapter taps, repeated search/filter typing, keyboard shortcuts) use `0ms` or subtle `<= 150ms` feedback only.
   - Occasional containers (`ModalBottomSheet`, `AlertDialog`, reader settings/TTS bars) use standard asymmetric transitions (`180–250ms` enter, `120–150ms` exit).
   - Rare surfaces (empty states, onboarding) keep settle time `<= 300ms` without long multi-stage stagger (`<= 50ms` step, never `200–400ms` stagger delays).
2. **Responsive Easing (Ban `ease-in` on UI)**:
   - Enter/Exit: strong ease-out (`CubicBezierEasing(0.23f, 1f, 0.32f, 1f)` or Material 3 emphasized decelerate). Never start slow (`ease-in`) on user-triggered entrances.
   - On-screen move/morph: `FastOutSlowInEasing` or `CubicBezierEasing(0.77f, 0f, 0.175f, 1f)`.
   - Sheets/Drawers: drawer curve (`CubicBezierEasing(0.32f, 0.72f, 0f, 1f)`) or interruptible non-bouncy spring (`Spring.DampingRatioNoBouncy`).
3. **Asymmetric Timing & Duration Cap**:
   - Interactive UI transitions stay `<= 250ms` (`<= 300ms` max). Exit MUST be faster than enter (e.g., `180–220ms` enter / `120–150ms` exit).
4. **Cohesive Press Feedback (2 Tiers)**:
   - Standardize press scale to `0.97f` (cards, buttons, CTAs) and `0.95f` (compact icon buttons) over `150ms` ease-out via `Modifier.graphicsLayer { scaleX; scaleY }`.
5. **Never Animate From Nothing**:
   - Never start UI scales at `0f` or `0.3f`. Combine `initialScale = 0.92f..0.95f` with `alpha = 0f -> 1f`.
6. **Preserve Exit Lifecycle (No Premature Unmount)**:
   - Never wrap `AnimatedVisibility` or an animated overlay inside a synchronous `if (item != null)` guard that destroys the composable before exit runs. Keep `AnimatedVisibility(visible = item != null)` mounted and retain the last non-null `cachedItem` during exit.
7. **Draw-Phase GPU Only & Lazy List Safety**:
   - Animate `alpha`, `scaleX/Y`, `translationX/Y`, and `rotationZ` inside `Modifier.graphicsLayer { ... }` or `drawBehind`. Ban frame-by-frame layout mutations (e.g., animating `Modifier.size(...)`, `padding`, `width`/`height` inside loops or large lists).
   - Never wrap `LazyColumn`/`LazyVerticalGrid` items in `AnimatedVisibility(visible = false)` with unsaved `remember` state; use `FadeInListItem` + `rememberBoundedAnimatedKeys()` from `LazyScrollHelpers.kt`.
8. **Interruptibility & Gesture Continuity**:
   - Use interruptible `animate*AsState`, `Animatable`, or springs instead of chained `delay()` sequences or conflicting snap-back and exit animations.
9. **Reduced Motion (`ANIMATOR_DURATION_SCALE == 0f`)**:
   - Read `Settings.Global.ANIMATOR_DURATION_SCALE` (or a shared reduced-motion helper) for custom `Animatable`, `graphicsLayer`, and `rememberInfiniteTransition` loops.
   - Reduced motion removes translation, scale, and infinite pulse loops while **preserving color and opacity state transitions** (`120–150ms` fade) so pressed/selected/loading states remain legible.
10. **Verify Runtime Behavior & Cross-File Composition**:
    - Verify actual Compose/Material 3 animation defaults instead of assuming wrappers handle reduced motion or easing automatically.
    - Check parent-to-child `Modifier` pass-throughs, multi-line `if (...)` conditional unmounts, and every caller of shared UI primitives.

## Required Audit Output Format

### Part 1 — Findings Table (REQUIRED)

Output ONE Markdown table with exact `file:line` references (never vertical `Before:`/`After:` blocks):

| Before | After | Why |
| :--- | :--- | :--- |

### Part 2 — Impact Tiers & Verdict (REQUIRED)

Group remaining commentary by impact tier (omit empty tiers):
1. **Feel-breaking regressions**
2. **Missed simplifications**
3. **Performance (GPU draw-phase vs layout/recomposition)**
4. **Interruptibility & timing**
5. **Origin, physicality & cohesion**
6. **Accessibility (reduced motion & touch feedback)**

Close with an explicit verdict: **`BLOCK`** or **`APPROVE`**.
````

### 2. `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/AGENTS.md`

```diff
-- **Reduced Motion**: Respect system animation/reduced-motion preferences (prefer opacity/fade fallback over heavy sliding or looping animations).
+- **Motion, Transitions & Reduced Motion**: Follow `.agents/skills/apptruyen-review-animations/SKILL.md` for all transitions and interactive feedback. Use strong ease-out (`CubicBezierEasing(0.23f, 1f, 0.32f, 1f)` or M3 emphasized decelerate; never `ease-in` on UI) with asymmetric timing (`180–220ms` enter, `120–150ms` exit; `<= 250ms` cap; `0ms` on high-frequency reader/typing controls). Standardize press feedback (`0.97f` cards/CTAs, `0.95f` compact icons, `150ms` via `graphicsLayer`), never scale from `< 0.9f`, and animate in the draw phase (`graphicsLayer`) instead of mutating layout `Modifier.size`/`padding` per frame. Keep `AnimatedVisibility`/overlays mounted with cached state during exit (ban synchronous `if (item != null)` unmount) and use `FadeInListItem` + `rememberBoundedAnimatedKeys()` in `LazyColumn`/`LazyVerticalGrid`. When `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`, disable movement/scale/infinite pulse loops while preserving opacity/color state transitions.
```

### 3. `[MODIFY]` `.agents/skills/apptruyen-audit/SKILL.md`

```diff
-4. Audit Vietnamese UI copy quality (`.agents/rules/03-vietnamese-ui.md`: STE-lite microcopy, 4 VI quality rules, canonical glossary) and Compose UX standards (`ui/AGENTS.md`: `ModalBottomSheet` vs `AlertDialog`, `Snackbar` recovery, Button loading/`>= 48.dp` touch targets, `WindowInsets`, Font Scale `1.3x`, Reduced Motion).
+4. Audit Vietnamese UI copy quality (`.agents/rules/03-vietnamese-ui.md`: STE-lite microcopy, 4 VI quality rules, canonical glossary) and Compose UX/motion standards (`ui/AGENTS.md` + `.agents/skills/apptruyen-review-animations/SKILL.md`: `ModalBottomSheet` vs `AlertDialog`, `Snackbar` recovery, Button loading/`>= 48.dp` touch targets, `WindowInsets`, Font Scale `1.3x`, asymmetric timing, `graphicsLayer` GPU motion, Reduced Motion).
 5. Audit structural & deep-module criteria (`deslop-please`): zero circular dependencies (`module-cycle`), no ad-hoc cross-feature/repository coupling (`tangle`), deterministic test clocks/timers (`time-in-test` — ban `Thread.sleep`/real delays in unit tests), `shallow-module` wide wrappers, `field-leak` external mutations of internal state, and first-principles refactor discipline.
 6. Check file/function budgets (`<= 800` lines — soft targets: `Screen`/`Scraper` `400–600`, `ViewModel`/`Repository`/`util` `300–500`; functions `<= 100` lines) as **advisory only** — flag `[MINOR]` only when exceeding cap AND mixing distinct responsibilities (never `[BLOCKER]`/`[MAJOR]` on cohesive or exempt files: resources/`strings.xml`, models, constants, tests) — and run Tier 2 verify (`ktlintCheck`, `:app:lint`, `testDebugUnitTest`, `assembleDebug`, `node --test .agents/scripts/*.test.js`, `node scripts/verify-docs.mjs`).
-7. Report findings grouped by `[BLOCKER]`, `[MAJOR]`, `[MINOR]` with `[SRC]` `file:line` references.
+7. **Post-Remediation Sweep & Complete QA Coverage**: After multi-file fixes, run a repo-wide negative scan checking cross-file composable/modifier pass-throughs, multi-line conditional unmounts, and every caller of modified primitives before reporting completion. Never silently skip UI/visual verification on key screens by citing environment friction when existing unit tests, `@Preview` renders (`android preview render`), or mocked/emulator flows can verify them.
+8. Report findings grouped by `[BLOCKER]`, `[MAJOR]`, `[MINOR]` with `[SRC]` `file:line` references.
```

### 4. `[MODIFY]` `.agents/skills/README.md`

```diff
 | Audit Clean Architecture, Kotlin/Room 3/Scraper rules, 100% Vietnamese UI (`/audit`) | [apptruyen-audit/SKILL.md](apptruyen-audit/SKILL.md) |
+| Audit Jetpack Compose animations, button feedback & container transitions | [apptruyen-review-animations/SKILL.md](apptruyen-review-animations/SKILL.md) |
 | Read-only blast-radius analysis before editing shared modules (`/how`, `/why`, `/recall`, `/blast-radius`) | [apptruyen-investigate/SKILL.md](apptruyen-investigate/SKILL.md) |
 | Remove dead code & flatten control flow with zero behavior change (`/simplify`) | [apptruyen-simplify/SKILL.md](apptruyen-simplify/SKILL.md) |
 
-> Alongside these 4 project-owned skills, 19 official Google Android skills remain installed and untouched under `.agents/skills/`.
+> Alongside these 5 project-owned skills, 19 official Google Android skills remain installed and untouched under `.agents/skills/`.
```

### 5. `[MODIFY]` `docs/changelog.md`

Insert under `## [Unreleased]` right above the `2026-12-29` section (Vietnamese STE-lite, zero banned fluff words):

```markdown
### Chuẩn kiểm toán Animation Compose & Quy trình hậu kiểm QA (`/learn` — 2026-12-30)

- **`.agents/skills/apptruyen-review-animations/SKILL.md`**: Tạo mới skill kiểm toán animation và chuyển cảnh Jetpack Compose / Material 3 gồm 10 tiêu chuẩn bắt buộc (thời lượng bất đối xứng `<= 250ms`, đường cong ease-out, phản hồi nhấn `0.97f`/`0.95f`, vẽ pha GPU qua `Modifier.graphicsLayer`, giữ trạng thái khi đóng `AnimatedVisibility`, `FadeInListItem` + `rememberBoundedAnimatedKeys()`, và `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` giữ nguyên chuyển màu/opacity), bảng báo cáo `Before | After | Why` và kết luận `BLOCK`/`APPROVE`.
- **`app/src/main/java/com/personal/apptruyen/ui/AGENTS.md`**: Thay mục `Reduced Motion` cũ bằng quy chuẩn `Motion, Transitions & Reduced Motion` liên kết trực tiếp tới `.agents/skills/apptruyen-review-animations/SKILL.md` (giữ nguyên ngân sách `always_on` ở `5.385 / 6.000` ký tự).
- **`.agents/skills/apptruyen-audit/SKILL.md` & `.agents/skills/README.md`**: Tích hợp kiểm tra motion Compose vào bước 4, bổ sung bước 7 (`Post-Remediation Sweep & Complete QA Coverage` — quét phủ định xuyên tệp, kiểm tra mẫu unmount đa dòng và cấm bỏ qua kiểm chứng UI khi đã có `@Preview`/unit test/mock), và đăng ký skill nội bộ thứ 5 vào danh mục (giữ nguyên 19 Android skills chính thức).
```

## Technical Plan

- `[NEW]` `.agents/skills/apptruyen-review-animations/SKILL.md`
  - Create the new project-owned Compose motion review skill with valid YAML frontmatter (`name: apptruyen-review-animations`, concise `description`), Operating Posture, Ten Non-Negotiable Compose Motion Standards, Required Audit Output Format (`Before | After | Why` table + 6 impact tiers + `BLOCK`/`APPROVE` verdict), and zero broken relative Markdown links.
- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/ui/AGENTS.md`
  - Replace line 9 (`- **Reduced Motion**: ...`) with the concrete `- **Motion, Transitions & Reduced Motion**: ...` contract referencing `.agents/skills/apptruyen-review-animations/SKILL.md`, keeping total file size strictly `<= 24,000` UTF-8 bytes (`~3,650` bytes).
- `[MODIFY]` `.agents/skills/apptruyen-audit/SKILL.md`
  - Update Step 4 to cite `.agents/skills/apptruyen-review-animations/SKILL.md`, asymmetric timing, and `graphicsLayer` GPU motion.
  - Insert Step 7 (**Post-Remediation Sweep & Complete QA Coverage**) and renumber the existing Step 7 reporting bullet to Step 8.
- `[MODIFY]` `.agents/skills/README.md`
  - Add the table row linking `[apptruyen-review-animations/SKILL.md](apptruyen-review-animations/SKILL.md)` with exact-case POSIX relative path directly beneath `apptruyen-audit/SKILL.md`.
  - Update the footer summary from `4 project-owned skills` to `5 project-owned skills` while keeping `19 official Google Android skills` unchanged.
- `[MODIFY]` `docs/changelog.md`
  - Prepend the concise `2026-12-30` Vietnamese STE-lite entry under `## [Unreleased]` summarizing all four governance file updates without adding relative links or banned fluff words.

## Risks -> Technical Controls

| Risk | Severity | Technical Control |
| :--- | :--- | :--- |
| Accidentally inflating `always_on` rule budget past `6,000` chars | High | Keep `.agents/rules/00-core.md` and `.agents/rules/01-workflow.md` untouched (`5,385 / 6,000` chars); verified automatically by `node scripts/verify-docs.mjs`. |
| Relative link breakage or Windows case/backslash mismatch in `.agents/skills/README.md` or new `SKILL.md` | Medium | Use exact-case POSIX relative link `apptruyen-review-animations/SKILL.md` in `.agents/skills/README.md` and backticks in other files; verified by `node scripts/verify-docs.mjs` (`collectOwnedSkillsMarkdown` + `existsExactCase`). |
| `ui/AGENTS.md` exceeding `24,000`-byte subtree contract cap | Low | Projected size is `~3,650` UTF-8 bytes (~15% of limit); explicitly spot-checked via PowerShell byte-count check during verification. |
| Out-of-scope runtime edits or test weakening | Medium | Zero `.kt`, `.xml`, Gradle, or test files are declared in `## Technical Plan`; V3.1 Code Freeze Hook prevents edits to undeclared paths. |
| `docs/plans/INDEX.md` drift after closing the plan | Low | Follow the mandatory Plan Closure Sequence (`Completed` status -> move to `docs/plans/archive/2026-12/` -> `node scripts/sync-plans-index.mjs` -> re-run `node scripts/sync-plans-index.mjs --check`). |

## Verification Plan

No Android source, resource, or Gradle files are modified in this governance-only change; Gradle Android build/lint/test commands are therefore not required unless an unexpected runtime file is touched.

### 1. Governance Verification Gate (PowerShell 5.1)

Run immediately after applying the 5 file edits:

```powershell
node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js; node scripts/verify-docs.mjs
```

### 2. Subtree Contract Byte Budget & Skill Catalog Spot-Check (PowerShell 5.1)

Verify `ui/AGENTS.md <= 24,000` UTF-8 bytes (`Length`), confirm all 4 governance/skill files exist with expected byte sizes, and verify the exact 5 `apptruyen-*` + 19 official Android skill directories under `.agents/skills`:

```powershell
Get-Item app/src/main/java/com/personal/apptruyen/ui/AGENTS.md; Get-Item .agents/skills/apptruyen-review-animations/SKILL.md; Get-Item .agents/skills/apptruyen-audit/SKILL.md; Get-Item .agents/skills/README.md; Get-ChildItem .agents/skills -Directory
```

### 3. Plan Closure Sequence (After All Verification Checks Pass)

1. Update this plan's header status line in one single-chunk edit to `Completed`.
2. Move this plan from `docs/plans/active/2026-12-30-adopt-animation-review-and-audit-qa-learnings-plan.md` to `docs/plans/archive/2026-12/2026-12-30-adopt-animation-review-and-audit-qa-learnings-plan.md`.
3. Run `node scripts/sync-plans-index.mjs` to update `docs/plans/INDEX.md`.
4. Re-run the full Governance Verification Gate and confirm every command exits `0`:

```powershell
node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js; node scripts/verify-docs.mjs; node scripts/sync-plans-index.mjs --check
```

## Test Contract

### Invariants (`requires` / `ensures`)

| Governance Target | `requires` (Preconditions) | `ensures` (Postconditions & Governance Invariants) |
| :--- | :--- | :--- |
| **`always_on` Rule Budget (`.agents/rules/00-core.md`, `01-workflow.md`)** | Existing `always_on` rule files total `5,385` chars (`<= 6,000`) with `0` GFM tables. | Both files remain byte-for-byte unmodified; `node scripts/verify-docs.mjs` reports `always_on rule chars: 5385 / 6000` (`<= 6,000`) and `DOCS_VERIFIED OK`. |
| **Subtree Contract Cap (`app/src/main/java/com/personal/apptruyen/ui/AGENTS.md`)** | Valid UTF-8 Markdown contract at `ui/AGENTS.md` containing existing Compose rules. | UTF-8 byte length remains strictly `<= 24,000` bytes (`~3,650` bytes); all existing sections (`100% Vietnamese UI`, `Jetpack Compose Only`, `Typography`, `Sheet vs. Dialog`, `Snackbar`, `Button & Touch Targets`, `Boundaries`, `Safety`) remain intact while line 9 upgrades to `Motion, Transitions & Reduced Motion` referencing `.agents/skills/apptruyen-review-animations/SKILL.md`. |
| **Owned Skill Discovery & Link Parity (`.agents/skills/README.md`, `.agents/skills/apptruyen-*/SKILL.md`)** | Directory `.agents/skills/` contains 19 official Android skills and 4 prior `apptruyen-*` skills. | Exactly 5 `apptruyen-*` directories exist (`apptruyen-audit`, `apptruyen-debug`, `apptruyen-investigate`, `apptruyen-review-animations`, `apptruyen-simplify`) alongside all 19 untouched official Android skills; `apptruyen-review-animations/SKILL.md` has valid YAML frontmatter (`name` + `description`), 10 Compose motion standards, `Before | After | Why` table, 6 impact tiers, and `BLOCK`/`APPROVE` verdict; every relative Markdown link across `.agents/skills/README.md`, `.agents/skills/apptruyen-*/**/*.md`, and `docs/changelog.md` uses POSIX `/` separators, exists on disk, and passes exact-case resolution (`existsExactCase === true`) with `0` errors in `verify-docs.mjs`. |
| **Audit Protocol Integrity (`.agents/skills/apptruyen-audit/SKILL.md`)** | Existing 7-step audit protocol covering Clean Architecture, banned APIs, Room 3, Vietnamese UI, `deslop-please`, and advisory file budgets. | Steps 1–3, 5, and 6 retain every original requirement without weakening; Step 4 links `.agents/skills/apptruyen-review-animations/SKILL.md`; Step 7 mandates cross-file negative Post-Remediation Sweep and Zero-Excuse QA Coverage; Step 8 preserves `[BLOCKER]`/`[MAJOR]`/`[MINOR]` + `[SRC]` reporting. |
| **Execution Safety & Plan Scope (`plan-scope.js`, `docs/plans/INDEX.md`)** | Plan declared with 5 concrete relative paths and zero mutating git commands. | Zero files outside the 5 declared paths (plus `docs/plans/INDEX.md` regenerated solely by `node scripts/sync-plans-index.mjs` upon archival) are created or modified; zero Kotlin/XML/Gradle files change; zero mutating git commands run; `node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js` passes `24/24` with zero weakened assertions; post-closure `node scripts/sync-plans-index.mjs --check` exits `0` (`PASS`). |

### Verification Check Matrix

- **TC-01 (`verify-docs.mjs`)**: Auto-scans `.agents/skills/apptruyen-review-animations/SKILL.md`, `.agents/skills/apptruyen-audit/SKILL.md`, `.agents/skills/README.md`, and `docs/changelog.md`; outputs `always_on rule chars: 5385 / 6000` and `DOCS_VERIFIED OK` with exit code `0`.
- **TC-02 (`node --test .agents/scripts/*.test.js .agents/scripts/hooks/*.test.js`)**: All 24 existing governance & hook tests pass (`24/24`, `0` fail, `0` skipped) with zero edits to any `.test.js` file.
- **TC-03 (Byte Budget & Skill Count Check)**: PowerShell spot-check confirms `ui/AGENTS.md` `<= 24,000` bytes (`~3,650` bytes), `apptruyen-review-animations/SKILL.md` exists with expected content, and exactly 5 `apptruyen-*` directories exist under `.agents/skills/`.
- **TC-04 (`sync-plans-index.mjs --check`)**: After archiving the completed plan and running `node scripts/sync-plans-index.mjs`, `--check` exits `0` with `[sync-plans-index] PASS: docs/plans/INDEX.md is up to date.`.

## Audit History
