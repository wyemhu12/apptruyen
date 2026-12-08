# Reviewer Evidence Bar (AppTruyen)

- Every `PASS` check MUST cite `[SRC] path:line` (real source/config/script, NEVER just quoting the plan) or `[CMD] exact command -> observed output`.
- Uncited claims are automatically downgraded to `UNVERIFIED` (`[MAJOR]`) and block approval.
- Dependency/API version claims MUST cite verified release notes (`[URL]`) or `app/build.gradle.kts` / Gradle output.
- New rules, guards, or validations MUST include both a **Wiring Probe** (proving runtime invocation) and a **Negative Probe** (proving failure on violation).
- Minimum **Critic Floor >= 3**: document at least 3 concrete `file:line` checks per audit run; if approving with 0 new findings, list >= 3 Attempted Attack Vectors with `[SRC]`/`[CMD]` evidence.
