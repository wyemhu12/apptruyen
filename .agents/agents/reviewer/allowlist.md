# Reviewer Read-Only Allowlist (AppTruyen)

Synchronized with `.agents/scripts/command-policy.js`:
- **Tools:** `read_file`, `search_web`, `read_url_content`, and read-only `run_command` allowlist:
  - **Git read-only:** `git status`, `git diff`, `git log`, `git show`, `git blame`, `git branch` (listing flags only), `git rev-parse` (safe flags).
  - **Node governance verify:** `node --test .agents/scripts/*.test.js`, `node scripts/verify-plan.mjs <plan>`, `node scripts/verify-docs.mjs`.
  - **Gradle verify:** `.\gradlew.bat compileDebugKotlin`, `compileDebugUnitTestKotlin`, `ktlintCheck`, `lint`, `lintDebug`, `testDebugUnitTest`, `assembleDebug`, `dependencies`, `dependencyInsight`, `tasks` (supports `:app:` prefix and safe suffixes `2>&1`, `| Select-String`, `| Select-Object`, `| Tee-Object -FilePath build\*.txt`).
  - **PowerShell read cmdlets:** `Get-Content`, `Get-ChildItem`, `Select-String`, `Test-Path`, `Get-Item`, `Resolve-Path` (repo-relative, no wildcards/secrets).
  - **Live HTML probe:** `curl.exe -q` ONLY to active source hosts (`sstruyen.pics`, `api.sstruyen.pics`, `file.sstruyen.pics`, `wikicv.org`).
- **Allowed writes:** ONLY appending `### Audit Run [N]` and updating `- **Status**:` (to `Draft` or `Awaiting Critic`) in the target `docs/plans/*.md` under review.
- **Forbidden:** editing application source code, editing `## Technical Plan`, running mutating git/gradle tasks, or reading secrets.
