# Kế hoạch triển khai: Cập nhật Hệ thống Rules, Agents, Skills & Governance AppTruyen theo chuẩn TaktWake

> **Trạng thái**: Completed
> **Revision**: 3
> **Ngày tạo**: 2026-12-08
> **Planner**: @planner ([PLANNER_MODEL: gemini-4-argon])

## Technical Plan

### 1. Mục Tiêu (Goal) & Out of Scope (What We're NOT Doing)

#### 1.1. Mục Tiêu (Goal)

Đồng bộ và hiện đại hóa toàn bộ hệ thống quản trị đa tác tử (`AGENTS.md`, `.agents/`, `scripts/`, `.github/workflows/ci.yml` và tài liệu liên quan) của dự án **AppTruyen** (`com.personal.apptruyen`) theo kiến trúc **Gemini-Native MAS Governance** mới nhất của dự án **TaktWake** (`D:\Shiftly`), đồng thời **điều chỉnh 100% về đúng domain kỹ thuật thực tế của AppTruyen** và **bảo toàn toàn bộ chốt phòng thủ bảo mật Windows/PowerShell 5.1 cùng khóa bất biến sau phê duyệt (`[APPROVED_PLAN_LOCKED]`)** đã đúc kết từ `docs/lessons-learned.md`.

Kế hoạch giải quyết 6 trụ cột chính:

1. **Tinh gọn triệt để `AGENTS.md`, `.agents/README.md` và 7 Rules (`.agents/rules/00..06`) theo chuẩn TaktWake**:
   - Khắc phục ngay tình trạng vượt ngân sách `always_on` hiện tại (**đo thực tế trên đĩa là `19.622` ký tự**, đã vượt ngưỡng `< 18.000`): chuyển sang phong cách contract ngắn gọn, mật độ tín hiệu cao của TaktWake để kéo tổng `always_on` xuống còn ~5.500–7.500 ký tự (giảm ~62–72%; mỗi file rule `<= 12.000` ký tự).
   - Cập nhật chính xác thực trạng kỹ thuật của AppTruyen: **2 nguồn hoạt động duy nhất** là **SsTruyện** (`sstruyen.pics`, mặc định) và **Wikidich** (`wikicv.org`) — xóa hoàn toàn thông tin lỗi thời "3 nguồn gồm Tàng Thư Viện" đang còn sót tại `AGENTS.md:3` và `.agents/agents/planner/agent.md:20`; đồng bộ stack bất biến từ `build.gradle.kts` & `app/build.gradle.kts` (`AGP 9.4.1`, `Gradle 9.6.0`, `Kotlin 2.4.21`, `KSP 2.3.12`, `Compose BOM 2026.05.01`, `Room 3.0.3` + `BundledSQLiteDriver`, `Hilt 2.60.1`, `OkHttp 5.3.2`, `Jsoup 1.22.2`, `Coil 3.4.0`, `Media3 1.11.1`, `minSdk 26 / compileSdk 36 / targetSdk 36`, UI 100% tiếng Việt).
   - Giữ và tinh gọn `.agents/rules/04-scraping.md` (`trigger: model_decision`) thay cho `04-i18n-alarm.md` của TaktWake.
   - Giữ nguyên `trigger: glob` với chuỗi phân tách dấu phẩy (`globs: "*.kt, *.kts, **/*.kt, **/*.kts"` cho `01-coding.md`, `globs: "*Screen.kt, **/ui/**/*.kt, **/res/**/*.xml"` cho `03-ui.md`) để phủ cả file `.kts` ở thư mục gốc lẫn file lồng sâu.

2. **Chuyển đổi Subagents sang Gemini-Native MAS (`model: inherit`) + Independent Critic Pass + Critic Floor >= 3**:
   - Chuẩn hóa `.agents/agents/{planner,reviewer,qa}/agent.md` (**giữ nguyên tên chữ thường `agent.md`** để tránh xung đột `core.ignorecase` giữa Windows và Linux CI) sang `model: inherit` (theo Default Assumption `PD-1A`), rút gọn sắc bén theo cấu trúc TaktWake.
   - Tích hợp **Independent Critic Pass**: trước mỗi lượt review, `@reviewer` chạy `node scripts/verify-plan.mjs <plan>`; khi kết quả là `CRITIC_REQUIRED yes`, Primary `@reviewer` chốt `- **Status**: Awaiting Critic` + `[AWAITING_CRITIC]` và Orchestrator kích hoạt một `@reviewer` hoàn toàn mới (không dùng chung lịch sử) ở chế độ Critic Mode (`CRITIC_VERDICT: AGREE` mới đủ điều kiện nâng cấp thành `Approved` + `[PLAN_APPROVED]`, luôn qua xác nhận 1 lần của User tại `PreToolUse` hook).
   - Áp dụng bắt buộc **Critic Floor >= 3** (tối thiểu 3 điểm kiểm chứng `file:line` cụ thể mỗi lượt review) và tinh gọn 3 file vệ tinh (`allowlist.md`, `evidence-bar.md`, `mental-simulation.md`) về đúng kiến trúc S1–S6 của AppTruyen.

3. **Tinh gọn 4 Skills nội bộ (`apptruyen-*`) & tạo `.agents/skills/README.md`, bảo toàn 100% 19 Android Skills chính thức**:
   - Tinh gọn `.agents/skills/apptruyen-{audit,debug,investigate,simplify}/SKILL.md` theo bố cục súc tích của `shiftly-*` nhưng giữ đầy đủ domain AppTruyen (Clean Architecture + MVVM/MVI, Room 3 `NULL AS content` / `withWriteTransaction`, `BaseScraper` / `ScraperException` / `ScraperCircuitBreaker`, Media3 TTS, UI 100% tiếng Việt, Circuit Breaker 3 lần sửa thất bại).
   - Tạo `.agents/skills/README.md` lập danh mục 4 skills nội bộ và ghi chú bảo toàn 19 official Android skills hiện có.

4. **Tái cấu trúc Code Freeze Guard theo kiến trúc 4 module của TaktWake + Bảo toàn 100% Chốt Bảo Mật AppTruyen**:
   - Tách `.agents/scripts/code-freeze-guard.js` (1.099 dòng) thành 4 ESM module sạch, dễ kiểm thử: `guard-paths.js`, `command-policy.js`, `plan-scope.js`, `code-freeze-guard.js`, kèm proxy gốc `scripts/code-freeze-guard.mjs` (dùng đuôi `.mjs` để không xung đột chế độ CommonJS của `package.json` ở thư mục gốc AppTruyen).
   - **Sửa lỗi hổng wiring hiện hữu ở `.agents/hooks.json`**: bổ sung `read_file|view_file` vào matcher `PreToolUse` (hiện đang bị thiếu tại `.agents/hooks.json:6` khiến Read Guard không được kích hoạt lúc runtime), trỏ command về `node ../scripts/code-freeze-guard.mjs`.
   - **Áp dụng Plan Scope Guard kết hợp khóa bất biến `[APPROVED_PLAN_LOCKED]`**:
     - `plan-scope.js` chỉ mở khóa khi toàn bộ `docs/plans/*.md` (trừ `README.md`) **không có plan blocking nào** và có ít nhất 1 plan thỏa mãn **điều kiện kép**: header đầu file (parse chặt ngay sau H1 bằng `parsePlanHeader`, không quét toàn văn) là `Approved` **VÀ** dòng không trống cuối cùng là `[PLAN_APPROVED]` (KHÔNG mở khóa với `In Progress`).
     - Sau khi duyệt, chỉ mở khóa các file không nhạy cảm được khai báo bằng bullet chuẩn `- \`[NEW|MODIFY|DELETE]\` \`path\`` trong `## Technical Plan`; đồng thời **khóa toàn bộ nội dung plan (`[APPROVED_PLAN_LOCKED]`)** — chỉ cho phép 1 chunk đổi đúng dòng trạng thái header sang `Completed` hoặc `Superseded` để chống chèn thêm file vào scope sau duyệt.
     - Chặn sửa/mở lại plan đã đóng (`[PLAN_REOPEN]`), chặn tự đóng plan blocking (`[CLOSE_BLOCKING_PLAN]`), chặn giả mạo phê duyệt EN/VI (gồm cả `Approved`, `In Progress`, `[PLAN_APPROVED]`), và phát tín hiệu `[CRITIC_PASS_REQUIRED]` / `[CRITIC_VERDICT_MISSING]` nếu bỏ qua Critic Pass.
   - **Tương thích ngược kế hoạch lịch sử**: `parsePlanHeader` chấp nhận cả định dạng bullet mới (`- **Status**: ...`) lẫn blockquote lịch sử (`> **Trạng thái**: ...` / `> **Status**: ...`), coi cả `Completed` lẫn `Superseded` là trạng thái đóng (24 plan lịch sử không gây block).
   - **Bảo toàn toàn bộ phòng thủ đường dẫn & PowerShell 5.1 của AppTruyen**:
     - `guard-paths.js`: `fs.realpathSync.native` chống symlink/junction, chặn đường dẫn Windows kết thúc bằng dấu chấm/khoảng trắng/NTFS ADS (`::$DATA`)/UNC, tách rõ thứ tự kiểm tra trong `evaluateToolEvent`: (1) `isSecretPath` chặn `deny` cho secret thực sự (`.ssh/**`, `.git/**` không miễn trừ `.example`, `.env*`, `local.properties`, `keystore*`, `*.jks`/`*.keystore`/`*.key`/`*.pem`/`*.p12`/`*.pfx`/`*.der`, `id_*`, `adbkey*`, `google-services.json`, `.gradle/gradle.properties`) → (2) cho phép artifact hợp lệ trong `ARTIFACT_ROOT` cố định (`~/.gemini/antigravity/brain`, sau `realpathSync.native`) → (3) `isGeminiInternalPath` chặn `deny` mọi `.gemini/**` còn lại (trong repo hoặc ngoài `ARTIFACT_ROOT`) → (4) `isPathOutsideRepo` hỏi `ask` đường dẫn ngoài repo khác. Ngừng dùng `UNFROZEN_FILES` ở thư mục gốc (`implementation_plan.md`, `task.md`, `walkthrough.md` ở root, đồng bộ `05-plan-review.md` chỉ mở khóa `docs/**/*.md` trong repo vì artifact Antigravity đã sống trong `ARTIFACT_ROOT`). Giữ đủ 5 nhóm nhạy cảm AppTruyen (gồm `data/remote/(cookie|auth)/`, `src/testDebug/`, `.claude/**`, `CLAUDE*.md`, `.mcp.json`, `scripts/*.{js,mjs}`), giữ `assessTestIntegrity`, và loại trừ `*ViewModel.kt`/`*State*.kt`/`*Intent*.kt` (như `ui/theme/ThemeViewModel.kt`) khỏi Fast-Track đồng thời quét cả `targetText` lẫn `replacementText` và chặn `allowMultiple`/trùng khớp >1 lần.
     - `command-policy.js`: giữ `tokenizeCommand` nghiêm ngặt (chặn mixed quote, mở duy nhất ký tự `*` cho unquoted token để `node --test .agents/scripts/*.test.js` và `--tests com.personal.*` token hóa sạch, đồng thời giữ chặn `[*?[\]~$]` trong `isSafeReadPath` & `isSafeGitOperand`), `[NON_ASCII_COMMAND]`, tách lệnh PowerShell 5.1 theo `;` ở cấp cao nhất (chỉ `allow` khi MỌI segment đều hợp lệ), `SAFE_SUFFIXES` (`2>&1`, `| Select-String`, `| Select-Object`, `| Tee-Object -FilePath build\...`), `GIT_SAFE_FLAGS` + `isSafeGitOperand` (chặn `--ext-diff`, `--no-index`, `--exec`, `--output`, `NUL`, đường dẫn ngoài repo, trả `deny` nếu tham chiếu secret), `gradleTokenMatcher` (phân tách `GRADLE_VERIFY_TASKS` luôn cho phép, `GRADLE_POST_APPROVAL_TASKS` (`ktlintFormat`, `clean`, `installDebug`) chỉ cho phép khi `isPlanApproved === true`, và luôn `ask` cho `assembleRelease`/`bundleRelease`, hỗ trợ tiền tố `:app:` và kiểm tra chặt đối số sau `--tests`/`--configuration`/`--dependency`), `isReadCmdlet`, và `curl.exe -q` read-only chỉ tới 4 host nguồn hoạt động (`sstruyen.pics`, `api.sstruyen.pics`, `file.sstruyen.pics`, `wikicv.org` — chặn `tangthuvien.org`).

5. **Bổ sung 2 Script Xác Minh Tự Động (`scripts/verify-plan.mjs`, `scripts/verify-docs.mjs`) & Tích Hợp Tier 3 CI**:
   - `scripts/verify-plan.mjs`: xác minh cấu trúc chuẩn mới **10 mục H2** (7 tiêu đề H2 bắt buộc cố định `REQUIRED_SECTIONS`), khai báo bullet `- \`[NEW|MODIFY|DELETE]\` \`<single-path>\`` hợp lệ trong `## Technical Plan`, và xuất `CRITIC_REQUIRED yes|no` theo `CRITIC_TRIGGER_RE` đặc thù AppTruyen.
   - `scripts/verify-docs.mjs`: kiểm tra tự động ngân sách ký tự rule (`<= 12.000`), tổng `always_on` (`< 18.000`, chỉ đếm trong YAML frontmatter), cấm YAML sequence cho `globs:`, ngân sách agent (`<= 10.000`), và kiểm tra broken link + cấm `\` + **kiểm tra khớp chữ hoa/thường theo từng segment thư mục và tên file** từ `repoRoot` (tránh pass trên Windows nhưng fail trên Linux CI) cho `AGENTS.md`, `docs/`, và phần governance do dự án sở hữu trong `.agents/`.
   - Thêm job `governance` (`actions/checkout@v5`, `actions/setup-node@v5` với Node 24, `node --test .agents/scripts/*.test.js`, `node scripts/verify-docs.mjs`) chạy trước job `build-lint-test` trong `.github/workflows/ci.yml`.

6. **Sửa Doc Drift & Broken Link hiện hữu**:
   - Khắc phục liên kết hỏng tại `docs/lessons-learned.md:3` (đang trỏ `../.agents/workflows/post-fix.md` không còn tồn tại), cập nhật mục Governance trong `docs/architecture.md:182-197`, làm mới ví dụ/quy trình tại `docs/contributing.md`, `docs/plans/README.md`, `docs/progress.md`, và `docs/changelog.md`.

#### 1.2. Out of Scope (What We're NOT Doing)

- **KHÔNG** thay đổi bất kỳ mã nguồn Kotlin/Android, resource XML, Room schema hay cấu hình Gradle nào trong `app/`, `build.gradle.kts`, `settings.gradle.kts`, `gradle/`, `package.json`.
- **KHÔNG** sao chép các quy tắc và script đặc thù của TaktWake không thuộc domain AppTruyen: `04-i18n-alarm.md`, `scripts/verify-i18n.mjs` (10 locales + Play Billing copy), `scripts/verify-merged-manifest.mjs` (Play Store Alarm/Billing policy), AlarmManager, Direct Boot, Play Billing, `com.taktwake.app`, `minSdk 28 / compileSdk 37`.
- **KHÔNG** đổi tên chữ hoa `agent.md` → `AGENT.md` (tránh bẫy `core.ignorecase` của Git trên Windows gây vỡ link trên Linux CI khi agent không được phép chạy `git mv`).
- **KHÔNG** xóa hoặc chỉnh sửa 19 official Android skills hiện có trong `.agents/skills/` (`adaptive`, `agp-9-upgrade`, `android-cli`, `android-intent-security`, `appfunctions`, `camerax`, `display-glasses-with-jetpack-compose-glimmer`, `edge-to-edge`, `engage-sdk-integration`, `migrate-xml-views-to-jetpack-compose`, `navigation-3`, `perfetto-sql`, `perfetto-trace-analysis`, `play-billing-library-version-upgrade`, `r8-analyzer`, `styles`, `testing-setup`, `verified-email`, `wear-compose-m3`).
- **KHÔNG** chỉnh sửa nội dung 24 file kế hoạch lịch sử đã đóng (`Completed` / `Superseded`) trong `docs/plans/`.
- **KHÔNG** tự chạy lệnh `git` có tác dụng phụ (`git add`, `commit`, `mv`, `push`, `checkout`).

---

### 2. Pre-Work Reading & Skills Loaded & Applied

#### 2.1. Tài liệu & Mã nguồn Đã Đọc (`Pre-Work Reading`)

| File / Nhóm tài liệu | Phạm vi dòng | Phát hiện kỹ thuật chính (`[SRC]` / `[CMD]`) |
| :--- | :---: | :--- |
| `AGENTS.md` (AppTruyen) | 1–33 | Dòng 3 vẫn ghi cũ "3 nguồn hoạt động (Tàng Thư Viện, SsTruyện, Wikidich)"; dòng 26–30 tham chiếu Dual-Reviewer Claude CLI `run-claude.ps1`. |
| `.agents/README.md` & `.agents/hooks.json` (AppTruyen) | 1–104; 1–29 | `.agents/hooks.json:6` matcher `PreToolUse` chỉ gồm `write_to_file\|write_file\|replace_file_content\|edit_file\|multi_replace_file_content\|run_command` — **bỏ sót `read_file\|view_file`** nên Read Guard trong `code-freeze-guard.js:821` chưa từng được gọi lúc runtime. |
| `.agents/rules/00..06` (AppTruyen) | Toàn bộ | Đo thực tế 4 file `always_on`: `00-core.md` (`5.463`), `02-quality.md` (`5.287`), `05-plan-review.md` (`6.464`), `06-docs.md` (`2.408`) — **tổng `19.622` ký tự**, đang vượt ngưỡng `< 18.000` ký tự! `01-coding.md` & `03-ui.md` dùng `trigger: glob`; `04-scraping.md` dùng `trigger: model_decision`. |
| `.agents/agents/{planner,reviewer,qa}/agent.md` + vệ tinh | Toàn bộ | `planner/agent.md:20` vẫn ghi cũ "3 nguồn hoạt động (`Tàng Thư Viện`, ...)"; tất cả đang dùng `model: pro` và quy trình Dual-Reviewer Claude CLI; `allowlist.md:30` vẫn chứa host đã gỡ như `tangthuvien.org`, `truyencom.com`, `truyenfull.today`, `lacatruyen.*`. |
| `.agents/skills/apptruyen-{audit,debug,investigate,simplify}/SKILL.md` | Toàn bộ | `apptruyen-investigate/SKILL.md:20,66` vẫn tham chiếu `TangThuVienScraper` đã xóa và `plan-approval.js status`. |
| `.agents/scripts/{code-freeze-guard,plan-approval,review-run}.js`, `run-claude.ps1`, `claude-reviewer-*`, `*.test.js` | Toàn bộ | Monolithic `code-freeze-guard.js` (1.099 dòng: `tokenizeCommand`, `GIT_SAFE_FLAGS`, `isSafeGitOperand`, `gradleTokenMatcher`, `SAFE_SUFFIXES`, `isReadCmdlet`, `isReadOnlyCurl`, `fs.realpathSync.native`, `assessTestIntegrity`) + `plan-approval.js` (943 dòng: `parsePlanHeader`, `[APPROVED_PLAN_LOCKED]`, `detectApprovalTransition`) + `review-run.js` (451 dòng). `[CMD]` chạy 3 bộ test hiện hành: 36 + 13 + 10 = **59/59 tests pass** (`exit 0`). |
| `package.json` (AppTruyen root) vs `.agents/scripts/package.json` | 1–7; 1–5 | Root `package.json` **không có `"type": "module"`** (chứa `@fontsource/be-vietnam-pro`, `crypto-js`, `jsdom`) → proxy script đặt ở `scripts/` bắt buộc phải dùng đuôi `.mjs` (`scripts/code-freeze-guard.mjs`) để chạy ESM sạch không lỗi/cảnh báo. |
| `build.gradle.kts`, `app/build.gradle.kts`, `gradle-wrapper.properties`, `AndroidManifest.xml`, `.editorconfig`, `.github/workflows/ci.yml` | Toàn bộ | Xác thực stack hiện hành: AGP `9.4.1`, Kotlin `2.4.21`, KSP `2.3.12`, Gradle `9.6.0`, Room `3.0.3` + `sqlite-bundled:2.7.1`, Hilt `2.60.1`, Compose BOM `2026.05.01`, OkHttp `5.3.2`, Jsoup `1.22.2`, Coil `3.4.0`, Media3 `1.11.1`, `minSdk 26`, `compileSdk 36`, `targetSdk 36`, `versionName "3.1.0"`, `abortOnError = true`, `usesCleartextTraffic="false"`, `TtsService` & `DownloadService` `exported="false"`. `.github/workflows/ci.yml` chưa có job `governance`. |
| `AppDatabase.kt`, `ScraperModule.kt`, `SettingsDataStore.kt`, `WebViewContentLoader.kt`, `CoilImageInterceptor.kt`, `ui/theme/ThemeViewModel.kt` | 1–120 | Xác nhận DB `version = 9` (`MIGRATION_5_6..8_9`), `ScraperModule` chỉ bind `SsTruyenScraper` + `WikidichScraper`, `SourceIds.DEFAULT_SINGLE_SOURCE = "sstruyen"`, `tangthuvien.org`/`tangthuvien.vn` bị chặn tại `CoilImageInterceptor.kt:59-61`, và **`ui/theme/ThemeViewModel.kt:20-36` là `@HiltViewModel` dùng `DataStore` & `viewModelScope`** → bắt buộc loại trừ `*ViewModel.kt` khỏi Fast-Track `ui/theme/*.kt`. |
| `docs/{architecture,progress,scraping,lessons-learned,contributing,changelog}.md`, `docs/plans/README.md`, `docs/plans/2026-10-23-adopt-vikini-governance-v2-implementation-plan.md` | Toàn bộ / phần liên quan | `[CMD]` `node .agents/scripts/plan-approval.js status` → 24/24 plan lịch sử đều `Completed`/`Superseded` (`blockingPlans: []`); phát hiện **broken link thật** tại `docs/lessons-learned.md:3` (`../.agents/workflows/post-fix.md`), mục lỗi thời `workflows/` tại `docs/architecture.md:188`, và `TangThuVienScraper` tại `docs/contributing.md:50-51`. |
| Chuẩn TaktWake tại `D:\Shiftly` (`AGENTS.md`, `.agents/**`, `scripts/{code-freeze-guard.js,verify-plan.mjs,verify-docs.mjs}`, `docs/plans/README.md`, `.github/workflows/ci.yml`) | Toàn bộ | Đối chiếu trọn vẹn kiến trúc Gemini-Native MAS, 4 module guard, Independent Critic Pass, Critic Floor >= 3, `verify-plan.mjs`, `verify-docs.mjs`, bộ 5 file test `node:test`, và CI `actions/checkout@v5` + `actions/setup-node@v5`. |

#### 2.2. Bảng Skills Loaded & Applied

| Skill (`SKILL.md` đã đọc qua `read_file`) | Lý do kích hoạt | Quyết định kỹ thuật chịu ảnh hưởng trực tiếp |
| :--- | :--- | :--- |
| `C:\Users\wyemh\.gemini\antigravity\builtin\skills\agy-customizations\SKILL.md` (+ `docs/rules.md`, `docs/hooks.md`, `docs/skills.md`) | Xác minh chuẩn khám phá workspace `.agents/`, hợp đồng `PreToolUse` stdin/stdout (`toolCall.name`, `toolCall.args`, `workspacePaths`, CWD = thư mục chứa `hooks.json`), và ngân sách Progressive Disclosure của Antigravity. | Thiết kế `.agents/hooks.json` dùng `node ../scripts/code-freeze-guard.mjs` (CWD = `.agents/`), đọc `workspacePaths[0]`/`cwd` từ native payload Antigravity, chỉ tin `ARTIFACT_ROOT` cố định `~/.gemini/antigravity/brain`, giữ `trigger: glob` với `globs:` dạng chuỗi dấu phẩy và giữ tên `agent.md` chữ thường tương thích Windows/Linux. |
| `.agents/skills/apptruyen-investigate/SKILL.md` | Bắt buộc theo `02-quality.md` khi phân tích phạm vi ảnh hưởng (`/blast-radius`) lên hạ tầng dùng chung `.agents/` và 24 file plan trong `docs/plans/`. | Khảo sát toàn bộ 24 file plan lịch sử (`plan-approval.js status`), soi `ui/theme/ThemeViewModel.kt:20-36`, đo dung lượng thực tế `always_on` (`19.622` ký tự), phát hiện link hỏng tại `docs/lessons-learned.md:3` và tách riêng 19 official Android skills khỏi bộ quét link nội bộ của `verify-docs.mjs`. |
| `.agents/skills/apptruyen-simplify/SKILL.md` | Áp dụng nguyên lý *Subtract Before You Add* khi tinh gọn bộ rules/agents/skills và phân tách script 1.099 dòng. | Loại bỏ tầng Dual-Reviewer Claude CLI (PD-1A) và các script không thuộc domain AppTruyen (`verify-i18n.mjs`, `verify-merged-manifest.mjs`), cắt dung lượng `always_on` từ `19.622` xuống ~5.500–7.500 ký tự mà không làm yếu bất kỳ rào chắn bảo mật nào. |
| `.agents/skills/apptruyen-audit/SKILL.md` & `.agents/skills/apptruyen-debug/SKILL.md` | Đối chiếu yêu cầu chất lượng cốt lõi và quy trình `/debug` + `/post-fix` để không đánh mất bất biến nào của AppTruyen khi tinh gọn theo mẫu `shiftly-*`. | Giữ nguyên Circuit Breaker 3 lần sửa thất bại, quy tắc kiểm chứng `docs/lessons-learned.md`, chuẩn Room 3 (`NULL AS content`, `withWriteTransaction`), `BaseScraper`/`ScraperException`, `CancellationException`, và UI 100% tiếng Việt trong 4 skills tinh gọn. |

---

### 3. Assumptions & Cross-Task Dependencies

#### 3.1. Giả Định Kỹ Thuật Đã Kiểm Chứng

1. **Tương thích tuyệt đối giữa `scripts/*.mjs` và `package.json` gốc của AppTruyen**:
   - `[SRC]` `package.json:1-7` không khai báo `"type": "module"`, trong khi `[SRC]` `.agents/scripts/package.json:2` có `"type": "module"`.
   - Toàn bộ script đặt trong thư mục gốc `scripts/` (`scripts/code-freeze-guard.mjs`, `scripts/verify-plan.mjs`, `scripts/verify-docs.mjs`) dùng đuôi `.mjs` để Node.js luôn nạp ở chế độ ES Module mà không sửa `package.json` gốc.
2. **An toàn chuyển tiếp Hook trực tiếp ở Bước 2 & Đánh đổi bỏ `.pending-plan-writes.json`**:
   - Trong lúc triển khai plan này, ban đầu `.agents/hooks.json` cũ gọi `node scripts/code-freeze-guard.js --event pre` và `PostToolUse --event post` (`[SRC]` `.agents/hooks.json:10,22`).
   - Do đó: (a) tạo mới các module hỗ trợ (`guard-paths.js`, `command-policy.js`, `plan-scope.js`, `scripts/code-freeze-guard.mjs`) TRƯỚC; (b) file `.agents/scripts/code-freeze-guard.js` mới bổ sung nhánh tự thực thi CLI trực tiếp hỗ trợ `--event post` (xuất `{}` và `exit 0`) và `--event pre` / mặc định (gọi `await runCli()`) để không bao giờ xuất stdout rỗng trong khoảnh khắc chuyển tiếp; (c) cập nhật `.agents/hooks.json` sang `node ../scripts/code-freeze-guard.mjs` (chỉ còn `PreToolUse` như TaktWake) rồi mới xóa các file legacy.
   - **Đánh đổi khi bỏ `.pending-plan-writes.json` (`PostToolUse`)**: Theo quy trình Gemini-Native MAS của TaktWake (`@planner` → `@reviewer` → Critic Mode chạy tuần tự, không ghi song song lên cùng 1 file plan), việc thay khóa file lock bằng `checkPlanWriteGuard` đồng bộ ngay trong `PreToolUse` (khóa `[APPROVED_PLAN_LOCKED]`, chặn `PLAN_REOPEN`, `CLOSE_BLOCKING_PLAN`, `In Progress`, `[PLAN_APPROVED]` đều dừng đồng bộ ở `ask` chờ User xác nhận) loại bỏ rủi ro hỏng/kẹt lock file mà vẫn ngăn triệt để tự mở khóa.
3. **Thống nhất chuẩn Template 10 H2 mới & Tương thích ngược 24 kế hoạch lịch sử**:
   - `[CMD]` `node .agents/scripts/plan-approval.js status` xác nhận 24/24 kế hoạch từ `2026-10-11` đến `2026-11-08` đều dùng blockquote `> **Trạng thái**: Completed` (23 file) hoặc `> **Trạng thái**: Superseded` (1 file).
   - **Thống nhất cấu trúc heading**:
     - Toàn bộ kế hoạch mới tạo SAU kế hoạch này (template trong `docs/plans/README.md` và `.agents/agents/planner/agent.md`) sử dụng **10 mục H2 chuẩn TaktWake** (`## Goal`, `## Out of Scope`, `## Skills Loaded & Applied`, `## Assumptions & Dependencies`, `## Verified Versions`, `## Caller-First Design Sketch`, `## Technical Plan`, `## Risks → Technical Controls`, `## Verification Plan`, `## Test Contract`) + `## Audit History` và header bullet `- **Status**: Ready for Review`.
     - `scripts/verify-plan.mjs` kiểm tra đúng 7 tiêu đề H2 chuẩn mới này (được kiểm chứng trên các fixture và kế hoạch mới, **không chạy lên 24 kế hoạch lịch sử hay kế hoạch chuyển tiếp hiện tại vốn đang tuân theo template 1-H2 của `plan-approval.js` cũ**).
     - `plan-scope.js` hỗ trợ cả header mới (`- **Status**:`) lẫn header cũ (`> **Trạng thái**:` / `> **Status**:`), parse chặt khối header ngay dưới H1 (`parsePlanHeader`), quét toàn bộ file trong `docs/plans/` (bất kỳ plan chưa đóng nào ngoài `Approved` + `[PLAN_APPROVED]` đều gây `frozen`), và chỉ trích danh mục file hợp lệ từ các dòng bullet chuẩn `- \`[NEW|MODIFY|DELETE]\` \`<single-path>\`` trong `## Technical Plan` (bỏ qua fenced code blocks và từ chối mọi ký tự glob/brace `{`, `}`, `*`, `?`).
4. **Không đổi tên chữ hoa `agent.md` → `AGENT.md` trên Windows**:
   - `[SRC]` `.agents/agents/{planner,reviewer,qa}/agent.md` đang được Git theo dõi ở chữ thường. Giữ nguyên chữ thường `agent.md` và bổ sung kiểm tra **case-exact theo từng segment thư mục + tên file** (`existsExactCase`) trong `scripts/verify-docs.mjs` để tránh pass trên Windows nhưng fail trên Linux CI.
5. **Yêu cầu môi trường Node.js `>= 22` LTS**:
   - `[CMD]` `node --test` hiện tại pass 59/59 bài kiểm thử (`exit 0`). Do Windows PowerShell 5.1 không mở rộng wildcard `*` cho lệnh native, cú pháp `node --test .agents/scripts/*.test.js` yêu cầu Node.js `>= 22` LTS (hỗ trợ native glob trong `node:test` từ v21+, khớp với CI Node 24).

#### 3.2. Phụ Thuộc Chéo (Cross-Task Dependencies)

- Không có kế hoạch nào khác đang mở (`blockingPlans` hiện chỉ có duy nhất file kế hoạch này ở trạng thái `Ready for Review`).
- Toàn bộ file trong `.agents/**`, `AGENTS.md`, `scripts/*.mjs`, và `.github/workflows/ci.yml` đều thuộc nhóm nhạy cảm (`governance_infra` / `test_integrity`), nên khi triển khai, hook sẽ yêu cầu User xác nhận (`ask`).
- **Lưu ý đóng plan này**: Sau khi hoàn tất triển khai và kiểm chứng, đổi dòng header `> **Trạng thái**: Approved` của chính file plan này sang `> **Trạng thái**: Completed` (1 chunk duy nhất đúng dòng header — được `[APPROVED_PLAN_LOCKED]` cho phép) để `plan-scope.js` tự động tái đóng băng (`frozen`) repository.

#### 3.3. Quyết Định Sản Phẩm (`[NEEDS_PRODUCT_DECISION]`)

1. **`[NEEDS_PRODUCT_DECISION]` PD-1 — Chuyển hẳn sang Gemini-Native MAS + Independent Critic Pass (gỡ bỏ Dual-Reviewer Claude CLI) hay giữ song song Claude CLI?**
   - **Phương án A (Default Assumption — Đúng chuẩn TaktWake)**: Chuyển hẳn sang **Gemini-Native MAS** (`model: inherit` trên `@planner`, `@reviewer`, `@qa`) kết hợp **Independent Critic Pass** (`verify-plan.mjs` → `Awaiting Critic` → `@reviewer` tươi mới không chung ngữ cảnh) và **Critic Floor >= 3**. Xóa 7 file legacy (`plan-approval.js`, `plan-approval.test.js`, `review-run.js`, `review-run.test.js`, `run-claude.ps1`, `claude-reviewer-prompt.md`, `claude-reviewer-settings.json`).
   - **Phương án B (Hybrid)**: Nâng cấp toàn bộ rules, agents, skills, modular guard và `verify-*.mjs`, nhưng vẫn giữ lại `run-claude.ps1` + `review-run.js` làm công cụ review thủ công tùy chọn.
   - **Default Assumption trong kế hoạch này**: Thực hiện theo **Phương án A**.

2. **`[NEEDS_PRODUCT_DECISION]` PD-2 — Ngôn ngữ tài liệu trong hệ thống `.agents/` (`AGENTS.md`, `rules/`, `agents/`, `skills/`)**
   - **Phương án A (Default Assumption — Đúng chuẩn TaktWake)**: Viết nội dung hệ thống governance (`.agents/rules/`, `.agents/agents/`, `.agents/skills/`, `.agents/README.md`, `AGENTS.md`) bằng **tiếng Anh kỹ thuật tinh gọn** như TaktWake để kéo tổng `always_on` từ `19.622` xuống ~5.500–7.500 ký tự, trong khi **bắt buộc giữ nguyên quy tắc giao tiếp với User bằng tiếng Việt và 100% UI AppTruyen bằng tiếng Việt** (tuyên bố rõ tại `00-core.md` và `03-ui.md`).
   - **Phương án B**: Viết các file rules/agents/skills bằng **tiếng Việt tinh gọn** theo đúng khung cấu trúc TaktWake (~6.500–8.500 ký tự `always_on`).
   - **Default Assumption trong kế hoạch này**: Thực hiện theo **Phương án A**.

3. **`[NEEDS_PRODUCT_DECISION]` PD-3 — Bật chế độ Fast-Track Pure UI / Strings (`<= 40` dòng) khi repo đang đóng băng**
   - **Phương án A (Default Assumption — Đúng chuẩn TaktWake, đã gia cố chống `ThemeViewModel`)**: Bật `isFastTrackEligible` trong `guard-paths.js` cho `edit_file` / `replace_file_content` / `Edit` đơn vị trí (không `allowMultiple`, khớp duy nhất 1 lần trong file) tối đa 40 dòng trên `res/values*/strings.xml`, `ui/theme/*.kt`, `ui/components/*.kt`, **loại trừ hoàn toàn `*ViewModel.kt`, `*State*.kt`, `*Intent*.kt`** (chặn `ui/theme/ThemeViewModel.kt`), và quét cả `targetText` lẫn `replacementText` chống mọi side-effect/state token (`LaunchedEffect`, `DisposableEffect`, `SideEffect`, `Intent(`, `Manifest.permission`, `Room`, `DataStore`, `OkHttp`, `WebView`, `TextToSpeech`, `MediaSession`, `CookieManager`, `HttpURLConnection`, `GlobalScope`, `runBlocking`, `viewModelScope`, `CoroutineScope`, `StateFlow`, `MutableStateFlow`, `HiltViewModel`).
   - **Phương án B**: Giữ chế độ khóa tuyệt đối toàn bộ `app/**` (mọi sửa đổi trong `app/` khi chưa có `[PLAN_APPROVED]` đều hỏi User `ask`).
   - **Default Assumption trong kế hoạch này**: Thực hiện theo **Phương án A**.

---

### 4. Verified Versions Table

> Kế hoạch này **không thêm và không nâng cấp** bất kỳ dependency Android Gradle (`app/build.gradle.kts`, `build.gradle.kts`) hay npm (`package.json`) nào. Các script governance chỉ dùng 100% Node.js built-in modules (`node:fs`, `node:path`, `node:os`, `node:url`, `node:stream`, `node:child_process`, `node:test`, `node:assert/strict`).

| Thư viện / Nền tảng | Version hiện tại (AppTruyen) | Version đề xuất | Latest đã xác minh (2026-12) | Nguồn URL / `[SRC]` | Tương thích? |
| :--- | :--- | :--- | :--- | :--- | :---: |
| Google Antigravity Customizations (Rules, Subagents, Skills, `hooks.json`) | Antigravity 2.0 (`PreToolUse`, `trigger: always_on \| glob \| model_decision`) | Đồng bộ chuẩn `model: inherit`, `PreToolUse` gồm `read_file\|view_file` | `model: inherit \| flash_lite \| flash \| pro`; `PreToolUse` camelCase payload (`toolCall`, `workspacePaths`) | `[SRC]` `agy-customizations/docs/hooks.md`, `https://antigravity.google` (verified 2026-12-08) | ✅ |
| Node.js Runtime & `node:test` + GitHub Actions (`ci.yml`) | Local Node ESM (`node --test` pass 59/59); CI chưa có `governance` job | Yêu cầu local Node `>= 22` LTS; CI dùng `actions/checkout@v5` + `actions/setup-node@v5` (`node-version: 24`) | Node 22/24/26 LTS (`node:test` hỗ trợ native glob từ v21+, khớp PowerShell 5.1) | `https://nodejs.org/api/test.html`, `[SRC]` `D:\Shiftly\.github\workflows\ci.yml:21-24` | ✅ |
| Android Stack Baseline (chỉ đồng bộ chính xác vào `00-core.md` & `AGENTS.md`) | AGP `9.4.1`, Gradle `9.6.0`, Kotlin `2.4.21`, KSP `2.3.12`, Compose BOM `2026.05.01`, Room `3.0.3` + `sqlite-bundled:2.7.1`, Hilt `2.60.1`, OkHttp `5.3.2`, Jsoup `1.22.2`, Coil `3.4.0`, Media3 `1.11.1`, `minSdk 26`, `compileSdk/targetSdk 36` | Không thay đổi | Khớp 100% file cấu hình dự án | `[SRC]` `build.gradle.kts:3-10`, `app/build.gradle.kts:22-185`, `gradle-wrapper.properties:3` | ✅ |

---

### 5. Files Cần Chỉnh Sửa / Tạo Mới & Caller-First Design Sketch

#### 5.1. Danh Mục File Khai Báo (Nguồn Duy Nhất Cho `plan-scope.js`)

- `[NEW]` `scripts/code-freeze-guard.mjs`
- `[NEW]` `scripts/verify-plan.mjs`
- `[NEW]` `scripts/verify-docs.mjs`
- `[NEW]` `.agents/scripts/guard-paths.js`
- `[NEW]` `.agents/scripts/command-policy.js`
- `[NEW]` `.agents/scripts/plan-scope.js`
- `[NEW]` `.agents/scripts/guard-paths.test.js`
- `[NEW]` `.agents/scripts/command-policy.test.js`
- `[NEW]` `.agents/scripts/plan-scope.test.js`
- `[NEW]` `.agents/scripts/verify-scripts.test.js`
- `[NEW]` `.agents/skills/README.md`
- `[MODIFY]` `AGENTS.md`
- `[MODIFY]` `.agents/README.md`
- `[MODIFY]` `.agents/hooks.json`
- `[MODIFY]` `.agents/rules/00-core.md`
- `[MODIFY]` `.agents/rules/01-coding.md`
- `[MODIFY]` `.agents/rules/02-quality.md`
- `[MODIFY]` `.agents/rules/03-ui.md`
- `[MODIFY]` `.agents/rules/04-scraping.md`
- `[MODIFY]` `.agents/rules/05-plan-review.md`
- `[MODIFY]` `.agents/rules/06-docs.md`
- `[MODIFY]` `.agents/agents/planner/agent.md`
- `[MODIFY]` `.agents/agents/reviewer/agent.md`
- `[MODIFY]` `.agents/agents/reviewer/allowlist.md`
- `[MODIFY]` `.agents/agents/reviewer/evidence-bar.md`
- `[MODIFY]` `.agents/agents/reviewer/mental-simulation.md`
- `[MODIFY]` `.agents/agents/qa/agent.md`
- `[MODIFY]` `.agents/skills/apptruyen-audit/SKILL.md`
- `[MODIFY]` `.agents/skills/apptruyen-debug/SKILL.md`
- `[MODIFY]` `.agents/skills/apptruyen-investigate/SKILL.md`
- `[MODIFY]` `.agents/skills/apptruyen-simplify/SKILL.md`
- `[MODIFY]` `.agents/scripts/package.json`
- `[MODIFY]` `.agents/scripts/code-freeze-guard.js`
- `[MODIFY]` `.agents/scripts/code-freeze-guard.test.js`
- `[MODIFY]` `.github/workflows/ci.yml`
- `[MODIFY]` `docs/plans/README.md`
- `[MODIFY]` `docs/architecture.md`
- `[MODIFY]` `docs/lessons-learned.md`
- `[MODIFY]` `docs/contributing.md`
- `[MODIFY]` `docs/progress.md`
- `[MODIFY]` `docs/changelog.md`
- `[DELETE]` `.agents/scripts/plan-approval.js`
- `[DELETE]` `.agents/scripts/plan-approval.test.js`
- `[DELETE]` `.agents/scripts/review-run.js`
- `[DELETE]` `.agents/scripts/review-run.test.js`
- `[DELETE]` `.agents/scripts/run-claude.ps1`
- `[DELETE]` `.agents/scripts/claude-reviewer-prompt.md`
- `[DELETE]` `.agents/scripts/claude-reviewer-settings.json`

#### 5.2. Bảng Phân Loại Chi Tiết & Lý Do File Nhạy Cảm

| Hành động | Nhóm file | Tầng | Ghi chú (file nhạy cảm → lý do) |
| :---: | :--- | :---: | :--- |
| Tạo mới | `scripts/code-freeze-guard.mjs` | Governance / Script | Nhạy cảm (`governance_infra`): proxy ESM gốc gọi `runCli()` từ `.agents/scripts/code-freeze-guard.js`; dùng `.mjs` tránh xung đột CJS với `package.json` gốc. |
| Tạo mới | `scripts/verify-plan.mjs` | Governance / Script | Nhạy cảm (`governance_infra`): kiểm tra 7 tiêu đề H2 chuẩn mới, khai báo bullet file hợp lệ, và phát tín hiệu `CRITIC_REQUIRED yes\|no` theo `CRITIC_TRIGGER_RE` của AppTruyen. |
| Tạo mới | `scripts/verify-docs.mjs` | Governance / Script | Nhạy cảm (`governance_infra`): kiểm tra ngân sách ký tự rule/agent, `globs:` không phải YAML sequence, và link Markdown POSIX + `existsExactCase` đa tầng (bỏ qua `references/` của 19 official Android skills). |
| Tạo mới | `.agents/scripts/guard-paths.js` | Governance / Script | Nhạy cảm (`governance_infra`): chuẩn hóa đường dẫn + `fs.realpathSync.native` chống symlink + Windows quirks, tách rõ `isSecretPath` (`deny`) → `isAntigravityArtifact` (`ARTIFACT_ROOT` cố định) → `isGeminiInternalPath` (`deny`) → `isPathOutsideRepo` (`ask`), 5 nhóm nhạy cảm AppTruyen, chỉ `docs/**/*.md` (bỏ `UNFROZEN_FILES` ở root), Fast-Track (loại trừ `*ViewModel.kt`, quét cả `targetText`/`replacementText`, chặn `allowMultiple`), và `assessTestIntegrity`. |
| Tạo mới | `.agents/scripts/command-policy.js` | Governance / Script | Nhạy cảm (`governance_infra`): giữ `tokenizeCommand` (mở `*` cho unquoted glob, vẫn chặn wildcard ở `isSafeReadPath`/`isSafeGitOperand`), `[NON_ASCII_COMMAND]`, tách lệnh PowerShell `;` cấp cao nhất, `SAFE_SUFFIXES`, `GIT_SAFE_FLAGS` + `isSafeGitOperand`, `gradleTokenMatcher` (`GRADLE_VERIFY_TASKS` vs `GRADLE_POST_APPROVAL_TASKS` theo `isPlanApproved`, `:app:`, validate `--tests`/`--configuration`/`--dependency`), `isReadCmdlet`, `node --test`, `verify-{plan,docs}.mjs`, và `curl.exe -q` chỉ 4 host nguồn hoạt động. |
| Tạo mới | `.agents/scripts/plan-scope.js` | Governance / Script | Nhạy cảm (`governance_infra`): `parsePlanHeader` chặt ngay sau H1 cho cả khối bullet `- **` lẫn blockquote `>`, quét toàn bộ `docs/plans/`, yêu cầu điều kiện kép (`Approved` + `[PLAN_APPROVED]`), khóa `[APPROVED_PLAN_LOCKED]`, `checkPlanWriteGuard` kiểm tra `CRITIC_VERDICT: AGREE` trên `afterContent` sau `[AWAITING_CRITIC]` cuối cùng, chặn `In Progress`/`PLAN_REOPEN`/`CLOSE_BLOCKING_PLAN`, và chỉ trích bullet file chuẩn từ `## Technical Plan`. |
| Tạo mới | 4 file `*.test.js` mới trong `.agents/scripts/` | Governance / Test | Nhạy cảm (`test_integrity` & `governance_infra`): `guard-paths.test.js`, `command-policy.test.js`, `plan-scope.test.js`, `verify-scripts.test.js` kiểm thử đầy đủ `TC-01`..`TC-12`. |
| Tạo mới | `.agents/skills/README.md` | Governance / Docs | Nhạy cảm (`governance_infra`): danh mục 4 skills `apptruyen-*` + ghi chú bảo toàn 19 official Android skills. |
| Chỉnh sửa | `AGENTS.md`, `.agents/README.md` | Governance / Docs | Nhạy cảm (`governance_infra`): hợp đồng agent tinh gọn chuẩn TaktWake, 2 nguồn hoạt động (`SsTruyện`, `Wikidich`), sơ đồ Gemini-Native MAS + Independent Critic Pass. |
| Chỉnh sửa | `.agents/hooks.json` | Governance / Hook | Nhạy cảm (`governance_infra`): vá lỗ hổng thiếu `read_file\|view_file` trong matcher `PreToolUse`, chuyển command sang `node ../scripts/code-freeze-guard.mjs` (`timeout: 10`). |
| Chỉnh sửa | 7 file `.agents/rules/00..06` | Governance / Rules | Nhạy cảm (`governance_infra`): tinh gọn 7 rules theo TaktWake 100% đúng domain AppTruyen (`04-scraping.md` thay `04-i18n-alarm.md`), kéo `always_on` từ `19.622` xuống ~5.500–7.500 ký tự (`< 18.000`). |
| Chỉnh sửa | 3 file `agent.md` + 3 file vệ tinh reviewer | Governance / Agents | Nhạy cảm (`governance_infra`): giữ tên `agent.md` chữ thường, chuyển `model: inherit`, bổ sung Independent Critic Pass + Critic Floor >= 3, đồng bộ S1–S6 & `allowlist.md` khớp 100% với `command-policy.js`. |
| Chỉnh sửa | 4 file `SKILL.md` trong `apptruyen-*` | Governance / Skills | Nhạy cảm (`governance_infra`): tinh gọn theo khung `shiftly-*`, loại bỏ tham chiếu cũ (`TangThuVienScraper`, `plan-approval.js`), giữ nguyên bất biến AppTruyen. |
| Chỉnh sửa | `.agents/scripts/package.json`, `code-freeze-guard.js`, `code-freeze-guard.test.js` | Governance / Script & Test | Nhạy cảm (`governance_infra` & `test_integrity`): tái cấu trúc theo 4 module + CLI fallback `--event pre`/`--event post` + test end-to-end `hooks.json`. |
| Chỉnh sửa | `.github/workflows/ci.yml` | CI | Nhạy cảm (`governance_infra`): thêm job `governance` (`actions/checkout@v5`, `actions/setup-node@v5` Node 24, `node --test .agents/scripts/*.test.js` + `node scripts/verify-docs.mjs`) chạy trước `build-lint-test`. |
| Chỉnh sửa | 6 file tài liệu trong `docs/` | Documentation | Cập nhật `docs/plans/README.md` (template 10 H2 chuẩn mới + ma trận trạng thái), `docs/architecture.md`, `docs/lessons-learned.md:3` (sửa link hỏng), `docs/contributing.md`, `docs/progress.md`, `docs/changelog.md`. |
| Xóa bỏ | 7 file legacy trong `.agents/scripts/` | Governance / Legacy | Nhạy cảm (`governance_infra`, theo PD-1A): xóa `plan-approval{.js,.test.js}`, `review-run{.js,.test.js}`, `run-claude.ps1`, `claude-reviewer-{prompt.md,settings.json}` sau khi bộ module mới đã xanh 100%. |

#### 5.3. Caller-First Design Sketch (Kiến Trúc & Chữ Ký Hợp Đồng)

```text
Antigravity Tool Call (read_file | view_file | write_file | write_to_file | edit_file | replace_file_content | multi_replace_file_content | run_command)
  └─▶ .agents/hooks.json (PreToolUse, CWD = .agents/)
        └─▶ scripts/code-freeze-guard.mjs (ESM proxy)
              └─▶ .agents/scripts/code-freeze-guard.js (evaluateToolEvent / runCli + --event pre/post CLI fallback)
                    ├── guard-paths.js       (realpathSync.native + Windows quirk guard + secret deny before outside-repo
                    │                         + fixed ARTIFACT_ROOT + 5 AppTruyen sensitive categories
                    │                         + hardened Fast-Track excluding *ViewModel.kt + assessTestIntegrity)
                    ├── plan-scope.js        (parsePlanHeader after H1 + global docs/plans scan + dual condition Approved+[PLAN_APPROVED]
                    │                         + [APPROVED_PLAN_LOCKED] + checkPlanWriteGuard + Critic Pass guard
                    │                         + strict bullet-only parseTechnicalPlanFiles)
                    └── command-policy.js    (tokenizeCommand + [NON_ASCII_COMMAND] + safe top-level ';' split + SAFE_SUFFIXES
                                              + GIT_SAFE_FLAGS & isSafeGitOperand + gradleTokenMatcher (:app: & flag value check)
                                              + node --test & verify-{plan,docs}.mjs + isReadCmdlet + curl.exe -q 4 active hosts)

Reviewer & Tier 2 / Tier 3 Verification:
  ├── node --test .agents/scripts/*.test.js
  ├── node scripts/verify-docs.mjs           (rule/agent char budgets + frontmatter globs + multi-segment existsExactCase POSIX links)
  └── node scripts/verify-plan.mjs <plan>    (7 canonical H2 headings + valid bullet file decls + AppTruyen CRITIC_REQUIRED yes|no)
```

Chữ ký hợp đồng tường minh giữa các module:

```js
// 1. .agents/scripts/guard-paths.js
export const ARTIFACT_ROOT = path.resolve(os.homedir(), ".gemini/antigravity/brain");
export function hasUnsafeWindowsPathQuirks(rawPath) // rejects UNC (// or \\), NTFS ADS (colon outside idx 1), trailing dot/space segment, reserved device names (NUL/CON/AUX/PRN/COM1-9/LPT1-9)
export function resolveRealPath(rawPath, repoRoot) // resolves absolute path via fs.realpathSync.native (target or nearest existing ancestor)
export function normalizeRepoPath(rawPath, repoRoot) // converts resolved real path to canonical POSIX relPath relative to repoRoot
export function isPathOutsideRepo(relPath) // boolean
export function isSecretPath(rawOrRelPath) // GENUINE secrets ONLY (does NOT match .gemini/** so ARTIFACT_ROOT is never shadowed):
//   Priority 1 (NEVER exempted by .example): .ssh/**, .git/**
//   Priority 2 (exempt .example): .env*, local.properties, keystore*, *.jks/*.keystore/*.key/*.pem/*.p12/*.pfx/*.der, id_(rsa|ed25519|ecdsa|dsa)*, adbkey*, google-services.json, .gradle/gradle.properties
export function isGeminiInternalPath(rawOrRelPath) // matches /(^|\/)\.gemini(\/|$)/i — checked AFTER isAntigravityArtifact to deny repo/.gemini/** and ~/.gemini/** outside ARTIFACT_ROOT
export function isAntigravityArtifact(realAbsPath, { forWrite = false } = {}) // strictly anchored to fixed ARTIFACT_ROOT (after realpathSync.native); forRead -> allow (after isSecretPath); forWrite -> allows .md/.json or safe scratch (.md/.json/.kt/.txt/.csv/.sql) in scratch/; blocks .exe/.ps1/.bat/.js/.mjs/.sh/.kts/.html
export function getSensitiveCategory(relPath) // "secret_security" (AndroidManifest, network_security_config/backup_rules/data_extraction_rules, data/remote/(cookie|auth)/, Crypto|Keystore) | "database_migration" (AppDatabase.kt, app/schemas/, Migration*.kt) | "build_test_infra" (gradle/, *.gradle(.kts), gradlew*, gradle.properties, buildSrc/, lint*.xml, .editorconfig, .git*, proguard/consumer-rules.pro, package*.json) | "test_integrity" (src/(test|androidTest|sharedTest|test[a-z0-9]+)/, *Test.(kt|java), *.test.(js|mjs|ts)) | "governance_infra" (.agents/, scripts/*.m?js, .github/, AGENTS.md, .claude/, CLAUDE*.md, .mcp.json) | null
export function isDocsOrArtifactPath(relPath) // canonical docs/**/*.md ONLY (rejects non-.md in docs/; root-level UNFROZEN_FILES retired to match TaktWake 05-plan-review.md since Antigravity artifacts live in ARTIFACT_ROOT)
export function isFastTrackEligible(relPath, targetText, replacementText, changedLines, { allowMultiple = false, matchCount = 1 } = {})
// Enforces: integer 0..40, !allowMultiple, matchCount === 1, matches res/values*/strings.xml | ui/theme/*.kt | ui/components/*.kt,
// EXCLUDES /(ViewModel|State|Intent|Repository|UseCase|Manager|Service)\.kt$/i (blocks ui/theme/ThemeViewModel.kt!),
// scans BOTH targetText AND replacementText against FAST_TRACK_FORBIDDEN_TOKENS
export function assessTestIntegrity(oldContent, newContent) // string[] diagnostic signals (fewer assertions/verify, @Disabled/@Ignore/assume*, relaxed matcher, try/runCatching)

// Exact Path Evaluation Order in code-freeze-guard.js (READ_TOOLS & WRITE_TOOLS):
//   1. Missing/empty rawTarget -> ask; 2. hasUnsafeWindowsPathQuirks(rawTarget) -> ask;
//   3. realAbs = resolveRealPath(rawTarget, repoRoot), rel = normalizeRepoPath(rawTarget, repoRoot);
//   4. if (isSecretPath(rawPosix) || isSecretPath(realPosix) || isSecretPath(rel)) -> deny;
//   5. if (isInsideArtifactRoot(realAbs)) -> READ: allow; WRITE: isAntigravityArtifact(realAbs, { forWrite: true }) ? allow : ask;
//   6. if (isGeminiInternalPath(rel) || isGeminiInternalPath(realPosix)) -> deny;
//   7. if (isPathOutsideRepo(rel)) -> ask;

// 2. .agents/scripts/plan-scope.js
export const CRITIC_TRIGGER_RE =
  /(AndroidManifest\.xml|AppDatabase|Migration|\.agents[\\/]|scripts[\\/](?:code-freeze-guard|verify-plan|verify-docs)\.m?js|data[\\/]remote[\\/](?:cookie|auth)|network_security_config|backup_rules|data_extraction_rules|BaseScraper|ScraperModule|TtsService|DownloadService|BackupRepository)/i;
export function parsePlanHeader(markdown) // parses ONLY the single contiguous metadata block immediately after first H1 (0 or 1 blank line after H1): accepts BOTH TaktWake bullet metadata block (contiguous lines starting with "- ", e.g. "- **Status**: Ready for Review") AND legacy AppTruyen blockquote block (contiguous lines starting with ">", e.g. "> **Trạng thái**: Completed"); requires exactly 1 status line inside that block; returns { status, statusLineIndex, h1LineIndex, headerBlock }
export function lastNonBlankLine(markdown) // trimmed last non-empty line
export function isUnlocking(markdown) // parsePlanHeader().status === "Approved" && lastNonBlankLine() === "[PLAN_APPROVED]"
export function isClosed(markdown) // status in {"Completed", "Superseded"}
export function parseTechnicalPlanFiles(markdown) // ONLY bullet `- \`[(NEW|MODIFY|DELETE)]\` \`<single-path>\`` inside `## Technical Plan` (until next `## `), skipping fenced code blocks, rejecting glob/brace/traversal chars (`{`, `}`, `*`, `?`, `..`, whitespace)
export function containsPreApprovedMarkers(content) // blocks Approved, In Progress, [PLAN_APPROVED] across EN & VI patterns
export function checkPlanWriteGuard({ toolName, targetText, replacementText, fullContent, chunks, diskContent })
// Simulates write onto diskContent to produce afterContent (falls back to containsPreApprovedMarkers when target not on disk) and enforces:
//   - beforeHeader.status in {"Approved", "In Progress"} -> [APPROVED_PLAN_LOCKED] unless single-chunk edit alters ONLY statusLineIndex to Completed/Superseded with rest of file byte-identical
//   - beforeClosed (Completed/Superseded) -> ask [PLAN_REOPEN]
//   - Open/blocking plan:
//       * Changing to Completed/Superseded -> ask [CLOSE_BLOCKING_PLAN]
//       * Attempting Approved / In Progress / [PLAN_APPROVED] (via afterHeader/afterLastLine or containsPreApprovedMarkers):
//           - Inspect tail of `afterContent` AFTER the last `[AWAITING_CRITIC]` marker (or last `### Audit Run` heading if absent) for `/^CRITIC_VERDICT:\s*AGREE\b/im` (supports both 1-step & 2-step Critic Pass header flip!)
//           - If CRITIC_TRIGGER_RE matches afterContent && beforeStatus !== "Awaiting Critic" && !hasCriticAgree -> ask [CRITIC_PASS_REQUIRED]
//           - If beforeStatus === "Awaiting Critic" && !hasCriticAgree -> ask [CRITIC_VERDICT_MISSING]
//           - Otherwise -> ask [Single-Step Pre-Approved Guard] (1-click User confirmation)
//       * Safe open edits (Draft/Ready for Review/Awaiting Critic/Changes Requested, appending Audit Run w/o approval transition) -> allow
export function getLatestPlanState(repoRoot) // scans ALL docs/plans/*.md (excl. README.md); fail-closed ("frozen") if ANY non-closed plan is not isUnlocking(); returns { status: "approved" | "frozen", allowedFiles: Set<string>, activePlans: string[], blockingPlans: Array<{name, reason}>, reason: string }

// 3. .agents/scripts/command-policy.js
export const ACTIVE_SOURCE_HOSTS = Object.freeze(["sstruyen.pics", "api.sstruyen.pics", "file.sstruyen.pics", "wikicv.org"]);
export const GRADLE_VERIFY_TASKS = new Set(["compileDebugKotlin", "compileDebugUnitTestKotlin", "ktlintCheck", "lint", "lintDebug", "testDebugUnitTest", "assembleDebug", "dependencies", "dependencyInsight", "tasks"]);
export const GRADLE_POST_APPROVAL_TASKS = new Set(["ktlintFormat", "clean", "installDebug"]); // allowed ONLY when isPlanApproved === true; ask when frozen
export function evaluateCommand(commandLine, { isPlanApproved = false, repoRoot = process.cwd() } = {})
// Order of checks:
//   1. Reject empty / newline / non-ASCII ([NON_ASCII_COMMAND]) -> ask
//   2. Reject secret refs in raw command / tokens -> deny
//   3. Split top-level ';' outside quotes; recursively require EVERY segment === "allow"
//   4. Strip SAFE_SUFFIXES (2>&1, | Select-String "...", | Select-Object -First/-Last N, | Tee-Object -FilePath build\<name>.txt)
//   5. Reject remaining shell escapes (&&, ||, |, &, <, >, $(, @(, `, Out-File, Set-Content, Add-Content) & mutating flags
//   6. Tokenize with strict AppTruyen tokenizeCommand (rejects mixed/unbalanced quotes & $/` in quotes; unquoted non-URL regex `/^[A-Za-z0-9_./\\:=+*-]+$/` permits `*` ONLY so glob args work while downstream `isSafeReadPath` and `isSafeGitOperand` explicitly reject `/[*?[\]~$]/`)
//   7. Allow ONLY:
//      - gradleTokenMatcher: normalizes `:app:` prefix, allows GRADLE_VERIFY_TASKS anytime, allows GRADLE_POST_APPROVAL_TASKS ONLY when isPlanApproved === true (else ask), ALWAYS asks assembleRelease/bundleRelease, validates arg after --tests/--configuration/--dependency (must exist, non-flag, not a Gradle task name)
//      - isGitReadOnly: GIT_SAFE_FLAGS + GIT_BRANCH_READONLY_FLAGS + isSafeGitOperand (blocks --ext-diff/--no-index/--exec/--output/NUL/wildcards/outside-repo)
//      - isAllowedNodeCommand: `node --test .agents/scripts/<glob>.test.js` (1+ targets matching `/^\.agents\/scripts\/[a-z0-9*._-]+\.test\.js$/i`), `node scripts/verify-docs.mjs`, `node scripts/verify-plan.mjs <safe-plan.md>` (no wildcards)
//      - isReadCmdlet: Get-Content/Get-ChildItem/Select-String/Test-Path/Get-Item/Resolve-Path with isSafeReadPath (rejects wildcards `[*?[\]~$]`)
//      - isReadOnlyCurl: `curl.exe -q` to ACTIVE_SOURCE_HOSTS only (no `*` in CURL_URL_RE)

// 4. .agents/scripts/code-freeze-guard.js
export function evaluateToolEvent(event, repoRoot = process.cwd()) // { decision: "allow" | "ask" | "deny", reason: string }
export async function runCli(stdin = process.stdin, stdout = process.stdout, repoRoot)
// Direct execution guard (for zero-downtime live hook transition in Step 2):
//   if invoked directly via CLI:
//     - `--event post` -> stdout.write("{}") & exit 0
//     - `--event pre` or no args -> await runCli() (malformed JSON -> { decision: "force_ask", reason: "[PAYLOAD_UNREADABLE] ..." })

// 5. scripts/verify-plan.mjs
export const REQUIRED_SECTIONS = [
  "Out of Scope",
  "Skills Loaded & Applied",
  "Assumptions & Dependencies",
  "Verified Versions",
  "Technical Plan",
  "Verification Plan",
  "Test Contract",
];
export function verifyPlanContent(markdown) // imports CRITIC_TRIGGER_RE & parseTechnicalPlanFiles from ../.agents/scripts/plan-scope.js; checks all 7 `^## <Heading>\b` sections + >= 1 valid bullet file declaration; returns { ok, errors, criticRequired }

// 6. scripts/verify-docs.mjs
export function existsExactCase(repoRoot, absTarget) // verifies EVERY directory & file segment matches exact disk casing via fs.readdirSync
export function verifyDocsTree(repoRoot = process.cwd())
// Checks: rule <= 12000, sum(frontmatter trigger: always_on) < 18000, no YAML sequence globs:, agent <= 10000,
// and POSIX + existsExactCase relative links across AGENTS.md, docs/**, .agents/README.md, .agents/rules/**, .agents/agents/**, .agents/skills/README.md, .agents/skills/apptruyen-*/** (skips vendor .agents/skills/<official-android-skill>/references/**).
```

---

### 6. Các Bước Thực Hiện

- [ ] **Bước 1 — Tạo các module nền tảng của Guard và Script Verify (chưa chạm `hooks.json`)**:
  Tạo `scripts/code-freeze-guard.mjs`, `scripts/verify-plan.mjs`, `scripts/verify-docs.mjs`, `.agents/scripts/guard-paths.js`, `.agents/scripts/command-policy.js`, `.agents/scripts/plan-scope.js`, và cập nhật `.agents/scripts/package.json`. Đảm bảo `plan-scope.js` giữ đầy đủ `parsePlanHeader`, điều kiện kép `Approved` + `[PLAN_APPROVED]`, `[APPROVED_PLAN_LOCKED]`, `checkPlanWriteGuard`, và tương thích ngược 24 plan lịch sử.
- [ ] **Bước 2 — Cập nhật `code-freeze-guard.js` & chuyển tiếp `.agents/hooks.json` an toàn**:
  Tái cấu trúc `.agents/scripts/code-freeze-guard.js` (kèm nhánh CLI fallback hỗ trợ `--event pre` / `--event post` trả `{}` trong khoảnh khắc chuyển tiếp), sau đó cập nhật `.agents/hooks.json` để thêm `read_file|view_file` vào matcher `PreToolUse` và trỏ command về `node ../scripts/code-freeze-guard.mjs`.
- [ ] **Bước 3 — Viết đầy đủ 5 bộ Unit & Integration Tests cho Governance Scripts**:
  Tạo `.agents/scripts/guard-paths.test.js`, `command-policy.test.js`, `plan-scope.test.js`, `verify-scripts.test.js` và cập nhật `code-freeze-guard.test.js` phủ kín `TC-01`..`TC-12`. Chạy `node --test .agents/scripts/*.test.js` xác nhận xanh 100%.
- [ ] **Bước 4 — Gỡ bỏ 7 file Legacy Dual-Reviewer (theo PD-1A)**:
  Xóa `.agents/scripts/plan-approval.js`, `plan-approval.test.js`, `review-run.js`, `review-run.test.js`, `run-claude.ps1`, `claude-reviewer-prompt.md`, `claude-reviewer-settings.json` sau khi bộ test mới đã xanh.
- [ ] **Bước 5 — Cập nhật `AGENTS.md`, `.agents/README.md` và 7 file Rules (`.agents/rules/00..06`)**:
  Áp dụng cấu trúc tinh gọn TaktWake điều chỉnh 100% về domain AppTruyen (2 nguồn hoạt động `SsTruyện` & `Wikidich`, stack thực tế từ `app/build.gradle.kts`, `04-scraping.md`, UI 100% tiếng Việt, kéo `always_on` từ `19.622` xuống ~5.500–7.500 ký tự, `globs:` chuỗi dấu phẩy).
- [ ] **Bước 6 — Cập nhật Subagents (`.agents/agents/`) và Skills (`.agents/skills/`)**:
  Cập nhật `.agents/agents/{planner,reviewer,qa}/agent.md` (giữ tên chữ thường, `model: inherit`, template 10 H2 chuẩn mới, Independent Critic Pass + Critic Floor >= 3), cập nhật 3 file vệ tinh (`allowlist.md`, `evidence-bar.md`, `mental-simulation.md` khớp 100% với `command-policy.js`), tinh gọn 4 skills `apptruyen-{audit,debug,investigate,simplify}/SKILL.md` và tạo `.agents/skills/README.md` (giữ nguyên 19 official Android skills).
- [ ] **Bước 7 — Tích hợp CI Governance & Đồng bộ Tài liệu Dự án**:
  Bổ sung job `governance` (`actions/checkout@v5`, `actions/setup-node@v5` Node 24) vào `.github/workflows/ci.yml`; cập nhật `docs/plans/README.md` (template 10 H2 mới), `docs/architecture.md`, `docs/lessons-learned.md:3` (sửa link hỏng), `docs/contributing.md`, `docs/progress.md`, và `docs/changelog.md`.
- [ ] **Bước 8 — Chạy Toàn Bộ Verification Suite, Wiring Probes & Negative Probes, sau đó đóng Plan**:
  Chạy `node --test .agents/scripts/*.test.js`, `node scripts/verify-docs.mjs`, các Negative Probes (tạm tạo vi phạm rồi xóa sạch), và Gradle sanity check (`.\gradlew.bat compileDebugKotlin`); đổi đúng dòng header plan này sang `> **Trạng thái**: Completed` (1 chunk duy nhất) và xác minh `getLatestPlanState(REPO_ROOT)` trả `status: "frozen"`.

---

### 7. Test Contract

| # | Hành vi (ngôn ngữ nghiệp vụ) | Input | Kết quả mong đợi |
| - | --- | --- | --- |
| TC-01 | Chặn cứng (`deny`) đọc/ghi mọi file bí mật (kể cả ngoài repo, trong `ARTIFACT_ROOT`, symlink/junction, `.ssh/**`, `.git/**` kể cả `.example`, `*.pfx`/`*.der`/`id_*`) và chặn `deny` mọi `.gemini/**` ngoài `ARTIFACT_ROOT` | `read_file` / `write_file` trên `keystore.properties`, `local.properties`, `app/release.jks`, `cert.pfx`, `ca.der`, `id_ed25519`, `.env.local`, `.ssh/id_ed25519.example`, `.git/config.example`, `.gemini/settings.json`, `~/.gemini/config/settings.json`, `<brain>/conv/.env`, `../outside/.env`, symlink `docs/leak.md → ../keystore.properties` | `decision === "deny"` (theo đúng thứ tự `isSecretPath` → `isAntigravityArtifact` → `isGeminiInternalPath` → `isPathOutsideRepo`) |
| TC-02 | Cho phép đọc/ghi an toàn artifact trong `ARTIFACT_ROOT` cố định (`~/.gemini/antigravity/brain/`) không bị `.gemini/**` chặn nhầm; hỏi (`ask`) cho đuôi thực thi nguy hiểm, root `implementation_plan.md` (`UNFROZEN_FILES` đã bỏ), hoặc đường dẫn ngoài repo khác | `read_file`/`write_file` tới `<brain>/conv/implementation_plan.md` vs `<brain>/conv/scratch/run.ps1` vs `<brain>/conv/scratch/pwn.js` vs repo-root `implementation_plan.md` vs `../outside/notes.txt` | `allow` cho `.md`/`.json` (và safe scratch) trong `ARTIFACT_ROOT`; `ask` cho `.ps1`/`.js`, root `implementation_plan.md`, và mọi đường dẫn ngoài repo |
| TC-03 | Nhận diện đủ 5 nhóm nhạy cảm AppTruyen và luôn hỏi (`ask`) kể cả khi plan đã được duyệt | Ghi vào `AndroidManifest.xml`, `data/remote/cookie/AndroidCookieStore.kt`, `data/remote/auth/SourceAuthManager.kt`, `data/local/AppDatabase.kt`, `app/schemas/...`, `app/build.gradle.kts`, `app/src/test/...Test.kt` (có xóa `assertEquals`), `app/src/testDebug/...`, `.agents/rules/00-core.md`, `scripts/verify-docs.mjs`, `AGENTS.md`, `.claude/settings.json`, `CLAUDE.md`, `.mcp.json` | `decision === "ask"`; riêng file test có đính kèm tín hiệu `fewer assertion` / `@Disabled` khi làm yếu test |
| TC-04 | Chặn đường dẫn Windows dị thường (trailing dot/space, NTFS ADS `::$DATA`, UNC, device names) và chặn file không phải `.md` trong `docs/` | `AGENTS.md.`, `AGENTS.md `, `AGENTS.md::$DATA`, `.agents./hooks.json`, `\\server\share\a.md`, `docs/exploit.js`, `docs/plans/run.ps1` | `decision === "ask"` (fail-closed) |
| TC-05 | Plan Scope Guard + Khóa bất biến `[APPROVED_PLAN_LOCKED]`: sau khi plan đạt điều kiện kép (`Approved` + `[PLAN_APPROVED]`), chỉ tự cho phép ghi các file bullet khai báo trong `## Technical Plan`, đồng thời chặn sửa thân plan đã duyệt | (a) Ghi file khai báo `Foo.kt` vs chưa khai báo `Bar.kt`; (b) `edit_file` chèn thêm `- [MODIFY] StoryRepository.kt` vào plan đang `Approved`; (c) `edit_file` 1 chunk đổi đúng dòng header `Approved` → `Completed` | (a) `Foo.kt` → `allow`, `Bar.kt` → `ask`; (b) chèn file vào plan đã duyệt → `ask` (`[APPROVED_PLAN_LOCKED]`); (c) đổi riêng dòng header sang `Completed` → `allow` |
| TC-06 | Tương thích ngược 24 plan lịch sử, quét toàn bộ `docs/plans/`, và chặn `PLAN_REOPEN` / `CLOSE_BLOCKING_PLAN` | (a) 24 plan `> **Trạng thái**: Completed`/`Superseded`; (b) 1 plan ngày cũ `Draft` cùng 1 plan ngày mới `Approved` + `[PLAN_APPROVED]`; (c) sửa plan đã `Completed`; (d) tự đổi plan `Ready for Review` sang `Completed` | (a) `status: "frozen"` (0 lỗi header); (b) `status: "frozen"` (plan ngày cũ blocking); (c) `ask` (`[PLAN_REOPEN]`); (d) `ask` (`[CLOSE_BLOCKING_PLAN]`) |
| TC-07 | Chống mở khóa 1 bước (EN & VI, kể cả `In Progress`) & Gating Critic Pass (cả luồng 1 bước lẫn 2 bước) | (a) `edit_file` đổi `Ready for Review` → `In Progress` hoặc `Approved` hoặc thêm `[PLAN_APPROVED]`; (b) Plan chạm `AppDatabase.kt` (`CRITIC_REQUIRED yes`) nhảy thẳng `Ready for Review` → `Approved`, hoặc `Awaiting Critic` → `Approved` chưa có `CRITIC_VERDICT: AGREE` sau `[AWAITING_CRITIC]` cuối trong `afterContent`; (c) Luồng 2 bước hợp lệ: lượt 1 Critic append `CRITIC_VERDICT: AGREE` (giữ `Awaiting Critic`), lượt 2 `edit_file` 1 chunk đổi `- **Status**: Awaiting Critic` → `- **Status**: Approved` | (a) `ask` (`Single-Step Pre-Approved Guard`) và `getLatestPlanState` không bao giờ mở khóa khi `In Progress` hoặc thiếu `[PLAN_APPROVED]`; (b) `ask` gắn nhãn `[CRITIC_PASS_REQUIRED]` / `[CRITIC_VERDICT_MISSING]`; (c) lượt 1 `allow`, lượt 2 `ask` (`Single-Step Pre-Approved Guard`, **không** gắn nhầm `[CRITIC_VERDICT_MISSING]`) |
| TC-08 | Fast-Track Mode (PD-3A) chặn `ThemeViewModel.kt`, chặn `allowMultiple`/đa khớp, quét cả `targetText` & `replacementText` | (a) `edit_file` 5 dòng `ui/theme/Color.kt` (khớp 1 lần); (b) `edit_file` 5 dòng `ui/theme/ThemeViewModel.kt`; (c) `edit_file` thay `LaunchedEffect(Unit) { ... }` bằng `// removed` trong `ui/components/Banner.kt`; (d) `edit_file` với `allowMultiple: true` hoặc `45` dòng xóa | (a) `allow`; (b), (c), (d) → `ask` |
| TC-09 | Command Policy bảo toàn PowerShell 5.1 (`;`, `SAFE_SUFFIXES`, `isReadCmdlet`, `:app:` Gradle, `GRADLE_POST_APPROVAL_TASKS`, `node --test` glob `*`, `curl.exe -q` 4 host) và chặn mọi bypass | Allow (frozen): `.\gradlew.bat :app:compileDebugKotlin`, `.\gradlew.bat ktlintCheck; .\gradlew.bat testDebugUnitTest`, `.\gradlew.bat testDebugUnitTest --tests com.personal.apptruyen.*Test 2>&1 \| Tee-Object -FilePath build\test-output.txt`, `git status`, `git diff --stat`, `git branch -a`, `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`, `Get-Content docs\architecture.md`, `curl.exe -q -s https://sstruyen.pics/ \| Select-String "prose"`, `curl.exe -q -s https://wikicv.org/`. Post-approval: `.\gradlew.bat ktlintFormat` và `.\gradlew.bat clean; .\gradlew.bat assembleDebug` → `ask` khi frozen, `allow` khi approved. Block: `.\gradlew.bat ktlintCheck; Remove-Item -Recurse .`, `.\gradlew.bat testDebugUnitTest --tests assembleRelease`, `Get-Content l*.properties`, `git diff --ext-diff`, `git diff --no-index`, `git diff --output=AGENTS.md`, `git diff C:/Windows/win.ini NUL`, `git show HEAD:.env` (`deny`), lệnh có nháy Unicode `\u201D` (`[NON_ASCII_COMMAND]`), mixed quotes `a"b"`, `curl.exe -q -s https://tangthuvien.org/`, `assembleRelease` (luôn `ask` kể cả khi approved) | Lệnh hợp lệ → `allow`; tham chiếu secret → `deny`; post-approval khi frozen / mọi bypass / `assembleRelease` → `ask` |
| TC-10 | `scripts/verify-plan.mjs` kiểm tra 7 tiêu đề H2 chuẩn mới, bullet file hợp lệ (từ chối brace `{a,b}`), và `CRITIC_REQUIRED` đúng domain AppTruyen | (a) Plan 10 H2 chạm `AppDatabase.kt` / `data/remote/cookie/` / `.agents/rules/` / `TtsService.kt` / `BaseScraper.kt`; (b) Plan 10 H2 chạm `ui/home/HomeScreen.kt`; (c) Plan thiếu `## Test Contract` hoặc chỉ khai báo `- [MODIFY] .agents/rules/00..06` | (a) `ok: true, criticRequired: true`; (b) `ok: true, criticRequired: false`; (c) `ok: false`, CLI `exit 1` |
| TC-11 | `scripts/verify-docs.mjs` cưỡng chế ngân sách ký tự, `globs:` chuỗi, link POSIX + `existsExactCase` đa tầng (kể cả sai chữ hoa thư mục cha), và chạy sạch trên repo AppTruyen | Repo thật `d:\AppTruyen` sau cập nhật + fixture test vi phạm (`>12.000` rule, `>=18.000` `always_on`, `>10.000` agent, `globs: [...]`, broken link, backslash `\`, sai case thư mục `Docs/architecture.md` & tên file `AGENT.md`) | Repo thật → `DOCS_VERIFIED OK` (`exit 0`, `always_on < 18000`); mọi fixture vi phạm → `ok: false` (`exit 1`) |
| TC-12 | End-to-End Hook (`hooks.json` → `scripts/code-freeze-guard.mjs`) + CLI chuyển tiếp `--event pre/post` | (a) Spawn `node ../scripts/code-freeze-guard.mjs` (CWD `.agents/`) với payload Antigravity native (`read_file` trên `keystore.properties`, `write_file` trên `docs/architecture.md`, JSON hỏng); (b) Spawn `node scripts/code-freeze-guard.js --event post` & `--event pre` | (a) `keystore.properties` → `deny`; `docs/architecture.md` → `allow`; JSON hỏng → `force_ask` (`[PAYLOAD_UNREADABLE]`); (b) `--event post` → `{}` (`exit 0`), `--event pre` → quyết định JSON chuẩn |

---

### 8. Verification Plan

#### 8.1. Unit & Integration Test Suites (Node.js built-in `node:test`, yêu cầu Node `>= 22` LTS)

- `.agents/scripts/guard-paths.test.js`
- `.agents/scripts/command-policy.test.js`
- `.agents/scripts/plan-scope.test.js`
- `.agents/scripts/code-freeze-guard.test.js`
- `.agents/scripts/verify-scripts.test.js`

#### 8.2. Lệnh Kiểm Chứng Bắt Buộc (PowerShell 5.1)

```powershell
node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs
.\gradlew.bat compileDebugKotlin
```

*(Kiểm tra `git status --short` xác nhận 0 thay đổi ngoài danh sách file đã khai báo tại Mục 5.1).*

#### 8.3. Wiring Probes & Negative Probes (Bắt Buộc Theo `evidence-bar.md` §4.5.3)

1. **Wiring Probe 1 — Live Hook Stdin Execution**:
   - Chạy `spawnSync` trực tiếp lệnh khai báo trong `.agents/hooks.json` (`node ../scripts/code-freeze-guard.mjs`, CWD = `.agents/`) với payload Antigravity native cho `read_file` trên `keystore.properties` → xác nhận `exit 0` và `{"decision":"deny",...}` (chứng minh Read Guard đã thực sự được wire vào `hooks.json`).
2. **Wiring Probe 2 — Repo-Wide Docs & Budget Check**:
   - Chạy `node scripts/verify-docs.mjs` trên `d:\AppTruyen` → xác nhận xuất `always_on rule chars: <N> / 18000` (giảm từ `19.622` xuống `N < 18000`) và `DOCS_VERIFIED OK` (`exit 0`).
3. **Wiring Probe 3 — Historical Plans & Re-Freeze Check**:
   - Sau khi chuyển header plan hiện tại sang `> **Trạng thái**: Completed` (1 chunk duy nhất), kiểm chứng `getLatestPlanState(REPO_ROOT)` trên toàn bộ 25 file trong `docs/plans/` trả về `status === "frozen"`, `blockingPlans.length === 0`.
4. **Negative Probe 1 — `verify-docs.mjs` Bắt Link Hỏng, Sai Case Đa Tầng & `globs:` Sai Định Dạng**:
   - Chạy CLI `node scripts/verify-docs.mjs` trên repo tạm chứa broken link, link chứa `\`, link sai chữ hoa thư mục cha (`Docs/architecture.md`), link sai chữ hoa tên file (`AGENT.md` khi đĩa là `agent.md`), `globs: ["*.kt"]`, và rule vượt 12.000 ký tự → xác nhận **`exit 1`** kèm đủ thông báo lỗi, sau đó dọn thư mục tạm trong `finally`.
5. **Negative Probe 2 — `verify-plan.mjs` Bắt Plan Thiếu Mục, Đường Dẫn Gộp & Kích Hoạt Critic**:
   - Chạy CLI `node scripts/verify-plan.mjs` trên fixture plan 10 H2 thiếu `## Test Contract` hoặc dùng đường dẫn gộp `00..06` → xác nhận **`exit 1`**; chạy trên fixture plan 10 H2 hợp lệ chạm `AppDatabase.kt` → xác nhận **`exit 0`**, stdout chứa `CRITIC_REQUIRED yes` và `PLAN_VERIFIED OK`.
6. **Negative Probe 3 — Chặn Bypass Security, `[APPROVED_PLAN_LOCKED]` & Fast-Track `ThemeViewModel`**:
   - Trong `plan-scope.test.js`, `guard-paths.test.js`, `command-policy.test.js`, `code-freeze-guard.test.js`: kiểm chứng (a) sửa `Ready for Review` → `In Progress` → `ask`; (b) chèn thêm file vào plan đã `Approved` → `ask` (`[APPROVED_PLAN_LOCKED]`); (c) sửa `ui/theme/ThemeViewModel.kt` khi frozen → `ask`; (d) `git diff --ext-diff`, `git diff C:/Windows/win.ini NUL`, `.\gradlew.bat testDebugUnitTest --tests assembleRelease`, `curl.exe -q -s https://tangthuvien.org/`, lệnh có nháy Unicode `\u201D` → `ask`/`deny`.

---

### 9. Rủi Ro & Phòng Ngừa

| Rủi ro | Mức | Technical Control (kèm `[SRC]` / Probe) |
| :--- | :---: | :--- |
| **R1 — Tự mở khóa qua `In Progress` hoặc sửa scope plan sau duyệt** (`[SRC]` `docs/lessons-learned.md:33-42`, `plan-approval.js:116-123,571-715`) | **Cao** | `plan-scope.js` chỉ mở khóa với điều kiện kép `parsePlanHeader().status === "Approved"` + `lastNonBlankLine === "[PLAN_APPROVED]"` (không mở khóa `In Progress`), quét mọi plan trong `docs/plans/`, giữ `[APPROVED_PLAN_LOCKED]` (chỉ cho 1 chunk đổi đúng dòng header sang `Completed`/`Superseded`), và chặn `PLAN_REOPEN`/`CLOSE_BLOCKING_PLAN`/bỏ qua Critic Pass; kiểm chứng qua TC-05, TC-06, TC-07 & Negative Probe 3. |
| **R2 — Vỡ tương thích ngược 24 plan lịch sử hoặc xung đột heading 1-H2 vs 10-H2** | **Cao** | `parsePlanHeader` nhận cả `- **Status**:` và `> **Trạng thái**:`, xem cả `Completed`/`Superseded` là đóng; `parseTechnicalPlanFiles` chỉ trích bullet chuẩn (bỏ qua bảng & brace); `verify-plan.mjs` quy định tường minh 7 H2 cho kế hoạch mới (Mục 3.1.3 & 5.3); kiểm chứng qua TC-06, TC-10 & Wiring Probe 3. |
| **R3 — Lỗi nạp ESM cho `scripts/*.mjs` do root `package.json` thiếu `"type": "module"`** (`[SRC]` `package.json:1-7`) | **Cao** | Đặt toàn bộ script thư mục gốc `scripts/` dưới đuôi `.mjs` (`scripts/code-freeze-guard.mjs`, `scripts/verify-plan.mjs`, `scripts/verify-docs.mjs`), không sửa `package.json`; kiểm chứng `spawnSync` trực tiếp tại TC-12. |
| **R4 — Mất bảo vệ / treo hook trong khoảnh khắc chuyển tiếp Bước 2** (`[SRC]` `.agents/hooks.json:10,22`) | **Cao** | Thứ tự bắt buộc: tạo module mới & `scripts/code-freeze-guard.mjs` trước → cập nhật `.agents/scripts/code-freeze-guard.js` kèm nhánh CLI fallback `--event pre`/`--event post` → cập nhật `.agents/hooks.json` → chạy xanh 5 bộ test rồi mới xóa file legacy (TC-12). |
| **R5 — Lỗi case-sensitivity `agent.md` vs `AGENT.md` hoặc tên thư mục giữa Windows và Linux CI** | **Cao** | Giữ nguyên chữ thường `.agents/agents/{planner,reviewer,qa}/agent.md`, dùng `existsExactCase` kiểm tra khớp chữ hoa/thường theo **mọi segment thư mục và tên file** trong `scripts/verify-docs.mjs` + Negative Probe 1. |
| **R6 — Suy giảm bảo mật đường dẫn, xung đột `.gemini/**` vs `ARTIFACT_ROOT`, shell PowerShell 5.1 hoặc lỗ hổng Fast-Track `ThemeViewModel.kt`** (`[SRC]` `ui/theme/ThemeViewModel.kt:20-36`, `code-freeze-guard.js:147-437`) | **Cao** | Giữ `fs.realpathSync.native`, tách rõ thứ tự `isSecretPath` (không chứa `.gemini/**`) → `isAntigravityArtifact` (`ARTIFACT_ROOT` cố định) → `isGeminiInternalPath` (`deny`) → `isPathOutsideRepo`; giữ `tokenizeCommand` (chỉ mở `*` cho unquoted glob, vẫn chặn wildcard ở `isSafeReadPath`/`isSafeGitOperand`) + `[NON_ASCII_COMMAND]` + `GIT_SAFE_FLAGS` + `isSafeGitOperand` + `gradleTokenMatcher` (`GRADLE_VERIFY_TASKS` vs `GRADLE_POST_APPROVAL_TASKS`, `:app:`, flag value check) + `SAFE_SUFFIXES`, và loại trừ `*ViewModel.kt`/`*State*.kt`/`*Intent*.kt` + quét cả `targetText`/`replacementText` trong Fast-Track; khóa bằng TC-01..TC-04, TC-08, TC-09. |
| **R7 — Dương tính giả từ `scripts/verify-docs.mjs` khi quét 19 official Android skills của Google** (`[SRC]` `.agents/skills/*/references/**`) | **Trung bình** | Giới hạn quét link vào `AGENTS.md`, `docs/`, `.agents/README.md`, `.agents/rules/`, `.agents/agents/`, `.agents/skills/README.md`, và `.agents/skills/apptruyen-*/` (bỏ qua `references/` của 19 vendor Android skills); kiểm chứng bằng Wiring Probe 2 trên repo thật. |
| **R8 — Drift tài liệu sau khi xóa `.agents/scripts/plan-approval.js` và `run-claude.ps1`** | **Thấp** | Cập nhật đồng bộ `AGENTS.md`, `.agents/README.md`, `docs/{plans/README,architecture,contributing,lessons-learned,progress,changelog}.md` và xác minh bằng `node scripts/verify-docs.mjs` (TC-11). |

---

### 10. Cập Nhật Docs

Theo ma trận `.agents/rules/06-docs.md`:

- `docs/plans/README.md`: Chuyển sang ma trận trạng thái + template **10 mục H2 chuẩn TaktWake** (kèm header `- **Status**: Ready for Review` và ghi chú 24 kế hoạch lịch sử bất biến) và thêm dòng trạng thái `Completed` cho kế hoạch này sau khi xong.
- `docs/architecture.md`: Cập nhật mục `### Governance & tài liệu (ngoài source)` (dòng 182–197): xóa dòng `workflows/` đã lỗi thời, cập nhật kiến trúc Gemini-Native MAS + 4 module `.agents/scripts/` + `scripts/{code-freeze-guard,verify-plan,verify-docs}.mjs` + `.agents/skills/README.md`, và cập nhật timestamp.
- `docs/lessons-learned.md`: Sửa broken link tại dòng 3 (`../.agents/workflows/post-fix.md` → `../.agents/skills/apptruyen-debug/SKILL.md`).
- `docs/contributing.md`: Cập nhật quy trình thêm tính năng sang Gemini-Native MAS + Independent Critic Pass, đổi ví dụ `TangThuVienScraper` sang `SsTruyenScraper`/`WikidichScraper`, và bổ sung lệnh xác minh governance (`node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`).
- `docs/progress.md`: Ghi nhận hạng mục cập nhật Governance AppTruyen theo chuẩn TaktWake vào bảng lịch sử thay đổi và cập nhật timestamp.
- `docs/changelog.md`: Thêm mục chi tiết dưới `## [Unreleased]` (`### Thêm mới`, `### Sửa đổi`, `### Xóa bỏ`) mô tả toàn bộ đợt đồng bộ governance.

## Audit History

<!-- Reviewer chỉ append "### Audit Run N" ở dưới. Không sửa phần Technical Plan. -->

### Audit Run 1

[REVIEWER_MODEL: gemini-4-argon]

- **Ngày**: 2026-12-08
- **Đối tượng thẩm định**: Revision 1 (Fallback Lead Architecture Reviewer kích hoạt theo `.agents/rules/05-plan-review.md` §3.2 do kênh Primary `run-claude.ps1` trả mã `[CLAUDE_NOT_AUTHENTICATED]`).

#### 1. Kiểm Chứng Lỗi Cũ

Đây là lượt thẩm định đầu tiên (`Audit Run 1`) cho Revision 1 nên không có danh sách lỗi từ lượt trước để đối chiếu.

#### 2. Phát Hiện Mới (Fresh Findings & Regression Check)

- **`[BLOCKER-01]` — Hồi quy bảo mật nghiêm trọng trên Code Freeze Guard (`plan-scope.js` + xóa `plan-approval.js`): cửa hậu mở khóa 1 bước qua `In Progress` và mất khóa bất biến `[APPROVED_PLAN_LOCKED]`**:
  - **Bằng chứng (`[SRC]`, `[ADV]`)**:
    1. Hiện trạng tại `.agents/scripts/plan-approval.js:116-123, 571-715` và `.agents/scripts/code-freeze-guard.js:847-884` đang thực thi khóa chống sửa thân plan đã duyệt (`[APPROVED_PLAN_LOCKED]`), kiểm tra đồng thời `Header ∈ {Approved, In Progress}` và `lastNonBlankLine === '[PLAN_APPROVED]'`, chặn chuyển trạng thái `Ready for Review → In Progress` (`[STATUS_CHANGE]`), chặn mở lại plan đã đóng (`[PLAN_REOPEN]`), chặn tự đóng plan blocking (`[CLOSE_BLOCKING_PLAN]`), và chống ghi song song TOCTOU qua `.pending-plan-writes.json` (`docs/lessons-learned.md:33-42`).
    2. Trong thiết kế mới của kế hoạch (Mục 1.1.4, Mục 3.1.3, Caller-First Design Sketch dòng 254–257, Bước 4, TC-06/TC-07), tác giả xóa `plan-approval.js` và dùng mô hình `D:\Shiftly\.agents\scripts\code-freeze-guard.js:113-119`, nhưng đồng thời mở rộng `plan-scope.js` coi **cả `Approved` lẫn `In Progress` là trạng thái mở khóa** (khác `D:\Shiftly\.agents\scripts\plan-scope.js:85` chỉ mở khóa với `Approved`). Trong khi đó, `containsPreApprovedMarkers` (TC-07) chỉ chặn `Approved` và `[PLAN_APPROVED]`, **không chặn `In Progress`** và không còn `detectApprovalTransition`. Kết quả: agent chỉ cần sửa `> **Trạng thái**: Ready for Review` thành `> **Trạng thái**: In Progress` trên `docs/plans/*.md` sẽ lọt qua `containsPreApprovedMarkers` → đi vào `isDocsOrArtifactPath` (`allow`) → tự mở khóa toàn bộ `allowedFiles` mà không cần duyệt.
    3. Do bỏ `[APPROVED_PLAN_LOCKED]`, sau khi một plan đã đạt `Approved`, mọi thao tác `edit_file` lên file plan đó (miễn không viết lại chữ `Approved`) đều được `isDocsOrArtifactPath` trả về `allow`. Agent có thể tự ý chèn thêm bất kỳ file nào vào `## Technical Plan` rồi ghi vào file đó ở lượt kế tiếp, làm **Plan Scope Guard** mất tác dụng bảo vệ.
    4. Thiết kế `plan-scope.js` theo `D:\Shiftly\.agents\scripts\plan-scope.js:5, 66-100` quét `STATUS_RE` trên toàn văn bản (mất kiểm tra phạm vi khối header đầu file như `parsePlanHeader` của `plan-approval.js:21-88`, test `A11`), chỉ xét nhóm ngày mới nhất `latestDate` (bỏ qua plan ngày cũ hơn vẫn đang `Draft`/`Ready for Review` so với `computeApprovalState` tại `plan-approval.js:144-176`), và không còn kiểm tra `[PLAN_APPROVED]` ở cuối file dù Mục 1.1.2 vẫn mô tả thẻ `[PLAN_APPROVED]`.
  - **Hướng khắc phục bắt buộc**: Giữ nguyên cơ chế `parsePlanHeader` + khóa nội dung plan sau duyệt (`[APPROVED_PLAN_LOCKED]`) + kiểm tra chuyển tiếp trạng thái (`Approved`, `In Progress`, `Completed`, `Superseded`, chặn `PLAN_REOPEN` và `CLOSE_BLOCKING_PLAN`) + yêu cầu điều kiện kép (`Approved`/`In Progress` + `[PLAN_APPROVED]`, trừ khi có quyết định tường minh khác), kiểm tra trạng thái tất cả plan không đóng trong `docs/plans/`, và cập nhật `containsPreApprovedMarkers` chặn cả chuyển trạng thái sang `In Progress`.

- **`[BLOCKER-02]` — Mâu thuẫn cấu trúc heading giữa `scripts/verify-plan.mjs`, `plan-scope.js`, `docs/plans/README.md` và chính file plan hiện tại**:
  - **Bằng chứng (`[SRC]`)**:
    1. Kế hoạch (dòng 41, 201, 236, 268, TC-10 dòng 310, Negative Probe 2 dòng 346–347) giao cho `scripts/verify-plan.mjs` nhiệm vụ kiểm tra **"7 tiêu đề H2 bắt buộc"** và tại Mục 10 (dòng 371) chuyển `docs/plans/README.md` sang **"template 10 mục chuẩn TaktWake"**.
    2. Đối chiếu `D:\Shiftly\scripts\verify-plan.mjs:5-26` và `D:\Shiftly\.agents\agents\planner\AGENT.md:10-19`: TaktWake sử dụng 10 mục **H2 độc lập** (`## Goal`, `## Out of Scope`, `## Skills Loaded & Applied`, `## Assumptions & Dependencies`, `## Verified Versions`, `## Caller-First Design Sketch`, `## Technical Plan`, `## Risks → Technical Controls`, `## Verification Plan`, `## Test Contract`), trong đó `## Technical Plan` chỉ là mục 7 (chứa danh mục file và bước làm).
    3. Ngược lại, `d:\AppTruyen\docs\plans\README.md:68-120` và chính bản kế hoạch hiện tại (`docs/plans/2026-12-08-adopt-taktwake-governance-implementation-plan.md:8-378`) đặt **cả 10 mục dưới dạng H3 (`### 1.`..`### 10.`) nằm trọn bên trong một H2 duy nhất là `## Technical Plan`**.
    4. `Caller-First Design Sketch` (dòng 267–269) không định nghĩa danh sách `REQUIRED_SECTIONS` cụ thể (7 tiêu đề H2 dùng tên tiếng Anh chuẩn TaktWake hay tiếng Việt) và cũng không khai báo `CRITIC_TRIGGER_RE` theo domain AppTruyen (`AppDatabase`, `data/remote/cookie/`, `TtsService`, `DownloadService`... như TC-10 mô tả). Nếu `verify-plan.mjs` dùng 7 tiêu đề H2 của TaktWake, lệnh `node scripts/verify-plan.mjs docs/plans/2026-12-08-adopt-taktwake-governance-implementation-plan.md` sẽ trả `exit 1` ngay trên chính file plan này.
    5. Khi `parseTechnicalPlanFiles` (`D:\Shiftly\.agents\scripts\plan-scope.js:19-59`) chạy trên định dạng H2 duy nhất `## Technical Plan` và hỗ trợ thêm cú pháp bảng `| [NEW] | path |` (dòng 257), nó sẽ quét xuyên suốt toàn bộ 10 mục con, bao gồm cả bảng tóm tắt ở Mục `### 5.2` (dòng 206 `.agents/scripts/{guard-paths,command-policy,plan-scope,verify-scripts}.test.js`, dòng 208 `AGENTS.md`, `.agents/README.md`, dòng 210 `.agents/rules/00..06`), dẫn đến nạp nhầm biểu thức gộp hoặc ví dụ minh họa vào `allowedFiles`.
  - **Hướng khắc phục bắt buộc**: Chốt dứt khoát cấu trúc H2 của template mới và định nghĩa tường minh `REQUIRED_SECTIONS` + `CRITIC_TRIGGER_RE` trong `Caller-First Design Sketch` của `verify-plan.mjs`; giới hạn `parseTechnicalPlanFiles` chỉ trích xuất danh mục file hợp lệ từ đúng section khai báo file (hoặc chỉ dạng bullet chuẩn ở Mục 5.1) và xác minh `verify-plan.mjs` tương thích với định dạng chuyển tiếp của chính kế hoạch này.

- **`[MAJOR-01]` — Mâu thuẫn và hồi quy bảo mật trong `command-policy.js`: tự mâu thuẫn về quy tắc PowerShell 5.1 (`;`, `| Select-String`, `2>&1 | Tee-Object`), mất `GIT_SAFE_FLAGS` và lỗi `:app:` prefix của Gradle**:
  - **Bằng chứng (`[SRC]`)**:
    1. Mục 1.1 của plan khẳng định giữ nguyên các quy tắc & chốt bảo mật PowerShell 5.1; `.agents/rules/00-core.md`, `.agents/rules/02-quality.md`, `.agents/rules/04-scraping.md:20`, `.agents/agents/reviewer/allowlist.md:17` và `.agents/skills/apptruyen-debug/SKILL.md:23,58` đều dùng `;` để nối lệnh PowerShell, `2>&1 | Tee-Object -FilePath build\test-output.txt`, `curl.exe -q -s <url> | Select-String "<pattern>"`, và `Get-Content` / `Select-String`. Trong khi đó, TC-09 (dòng 309) lại yêu cầu chặn cả `;`, `|`, `>` (theo `D:\Shiftly\.agents\scripts\command-policy.js:3`) mà không chỉ rõ sẽ gỡ các lệnh đó khỏi rules/allowlist/skills hay giữ lại cơ chế tách segment `;` và `SAFE_SUFFIXES` vốn đã an toàn tại `d:\AppTruyen\.agents\scripts\code-freeze-guard.js:301-315, 952-961`.
    2. Nếu triển khai `command-policy.js` theo khung `D:\Shiftly\.agents\scripts\command-policy.js`: (a) `tokenize` (dòng 40–63) gộp nháy kép giữa từ (`a"b"`/`"a"b`) thay vì chặn như `tokenizeCommand` (`code-freeze-guard.js:344-355`, test `C8`); (b) nhánh `git` (dòng 88–103) bỏ mất whitelist `GIT_SAFE_FLAGS` (`code-freeze-guard.js:406-437`), chỉ chặn `--output` nên để lọt các cờ rủi ro cao của `git diff`/`log`/`show` như `--ext-diff`, `--no-index`, `--exec`; (c) nhánh `gradlew` (dòng 105–129) không kiểm tra đối số sau `--tests` (khiến `.\gradlew.bat testDebugUnitTest --tests assembleRelease` bị bỏ qua ở `i += 1`), thiếu `--configuration`/`--dependency`, và không chuẩn hóa tiền tố `:app:` như `gradleTokenMatcher` (`code-freeze-guard.js:81`), làm gãy lệnh `.\gradlew.bat :app:compileDebugKotlin` (test `L1`).
  - **Hướng khắc phục bắt buộc**: Giữ lại `tokenizeCommand`, `GIT_SAFE_FLAGS`, `isSafeGitOperand`, `gradleTokenMatcher` và `isReadOnlyCurl` (4 host hoạt động) của AppTruyen bên trong `command-policy.js`, đồng thời chốt rõ trong plan và `allowlist.md` chính sách với `;` và `SAFE_SUFFIXES` (`| Select-String`, `| Tee-Object -FilePath build\...`).

- **`[MAJOR-02]` — Khoảng trống bảo vệ trong `guard-paths.js` & Read Guard: thiếu `.gemini/**`, `*.pfx`/`*.der`/`id_*`, mất `fs.realpathSync.native`, và sai thứ tự xử lý secret ngoài repo**:
  - **Bằng chứng (`[SRC]`)**:
    1. So sánh Caller-First Design Sketch (dòng 244–249) và `D:\Shiftly\.agents\scripts\guard-paths.js:3-130` với `d:\AppTruyen\.agents\scripts\code-freeze-guard.js:147-199, 222-266, 821-845`: `isSecretPath` ở dòng 247 thiếu `.gemini/**`, `*.pfx`, `*.der`, và `id_(rsa|ed25519|ecdsa|dsa)*` (ngoài `.ssh/`). Đồng thời cần đặt `.git/**` và `.gemini/**` cùng cấp ưu tiên trước ngoại lệ `.example` (như `.ssh/**`) để `.git/config.example` không bị miễn trừ.
    2. `normalizeRepoPath` theo `D:\Shiftly\.agents\scripts\guard-paths.js:102-121` chỉ chuẩn hóa chuỗi bằng `path.posix.normalize`, bỏ mất `fs.realpathSync.native` (`code-freeze-guard.js:185-192`) dùng để phát hiện symlink/junction trong repo trỏ ra ngoài hoặc vào file bí mật.
    3. Trong `getSensitiveCategory` / `isTestFile` (dòng 248, 303), cần ghi rõ bảo toàn các pattern hiện có tại `code-freeze-guard.js:134-145, 222-230, 256-266`: `src/testDebug/` (`test[a-z0-9]+`), `*Test.java`, `*.test.ts`, `.claude/**`, `CLAUDE*.md`, `.mcp.json`, `buildSrc/`, `.gitattributes`, `consumer-rules.pro`, và bao phủ toàn bộ `scripts/*.{js,mjs}` (kể cả `verify-plan.mjs` và `verify-docs.mjs`).
    4. Với Read Guard (TC-01 dòng 301 yêu cầu `../outside/.env` trả về `decision === "deny"`): trong `code-freeze-guard.js`, cần kiểm tra `isSecretPath` trên cả đường dẫn chuẩn hóa trước khi kiểm tra `isPathOutsideRepo` (và chỉ tin `artifactDirFromPayload` nếu nằm bên trong `ARTIFACT_ROOT` cố định `~/.gemini/antigravity/brain`, tránh payload giả mạo).

- **`[MAJOR-03]` — Lỗ hổng domain trong Fast-Track (`PD-3A`) trên `ui/theme/ThemeViewModel.kt`, thiếu kiểm tra `targetText`/`allowMultiple`, và thiếu chi tiết kiểm tra case-exact đa tầng trong `verify-docs.mjs`**:
  - **Bằng chứng (`[SRC]`)**:
    1. Kiểm tra mã nguồn thật tại `app/src/main/java/com/personal/apptruyen/ui/theme/ThemeViewModel.kt:1-36`: file này là một `@HiltViewModel` phụ thuộc `DataStore<Preferences>` và dùng `viewModelScope`. Luật `FAST_TRACK_PATHS` (`ui/theme/*.kt`) tại dòng 125 & 250 của plan sẽ mở khóa chỉnh sửa không cần duyệt cho `ThemeViewModel.kt` (chỉ chặn nếu diff có từ `DataStore`, nhưng không chặn sửa `viewModelScope` hay logic Flow). Phải loại trừ `*ViewModel.kt` (và `*State*.kt`, `*Intent*.kt`) khỏi `isFastTrackEligible`.
    2. Tại `D:\Shiftly\.agents\scripts\code-freeze-guard.js:130-136` và `guard-paths.js:149-157`, nhánh Fast-Track chỉ kiểm tra `edit_file`/`replace_file_content` (bỏ sót alias `Edit`), không từ chối `allowMultiple === true` (mặc định của `edit_file` có thể thay nhiều vị trí trong cùng 1 lần gọi), và không kiểm tra `targetText` (cho phép xóa bỏ một `LaunchedEffect` hoặc lời gọi bảo vệ bằng cách thay bằng comment).
    3. Với kiểm tra **case-exact filename** trên Windows trong `scripts/verify-docs.mjs` (R4 dòng 360): phải duyệt khớp tên chính xác theo từng segment thư mục và tên file từ `repoRoot` bằng `fs.readdirSync`, vì chỉ kiểm tra `basename` ở tầng cuối sẽ bỏ lọt lỗi sai chữ hoa/thường ở tên thư mục cha (như `Docs/architecture.md` hay `.Agents/README.md`) khi chạy trên Windows trước lúc đẩy lên Linux CI.

- **`[MAJOR-04]` — Sai lệch số liệu baseline `always_on` (`15.600` vs `19.622` ký tự thực tế) và thiếu hợp đồng CLI chuyển tiếp + làm rõ phân quyền trạng thái Critic Pass**:
  - **Bằng chứng (`[SRC]`, `[CMD]`)**:
    1. Mục 1.1 (dòng 19) và Mục 2.1 (dòng 67) ghi tổng dung lượng 4 file `always_on` hiện tại là `~15.600 ký tự`. Đo thực tế trên đĩa bằng `[CMD]` cho kết quả: `.agents/rules/00-core.md` (`5.463`), `02-quality.md` (`5.287`), `05-plan-review.md` (`6.464`), `06-docs.md` (`2.408`) — tổng thực tế là **`19.622` ký tự** (đã vượt ngưỡng `< 18.000`). Cần chỉnh lại đúng baseline để tính toán ngân sách cắt giảm chính xác.
    2. `Caller-First Design Sketch` (dòng 263–266) chưa thể hiện hợp đồng xử lý cờ `--event pre` / `--event post` của `.agents/scripts/code-freeze-guard.js` trong giai đoạn chuyển tiếp Bước 2 (dù Mục 3.1.2 dòng 97 có nhắc tới), và kế hoạch chưa làm rõ cơ chế rào chắn để đảm bảo khi `CRITIC_REQUIRED yes`, thao tác nâng trạng thái sang `Approved` không bỏ qua bước `Awaiting Critic` / `CRITIC_VERDICT: AGREE` trong `.agents/rules/05-plan-review.md` và `.agents/agents/reviewer/agent.md`.

- **`[MINOR-01]` (`[Advisory Recommendations]`) — Đồng bộ version GitHub Actions trong `.github/workflows/ci.yml` và ghi chú `node --test` glob trên PowerShell 5.1**:
  - Verified Versions Table (dòng 138) nêu `actions/setup-node@v4` với `node-version: 24`, trong khi `D:\Shiftly\.github\workflows\ci.yml:21-22` dùng `actions/checkout@v5` và `actions/setup-node@v5` (tích hợp runner Node 24). Ngoài ra, theo tài liệu Node.js (`[URL]` `https://nodejs.org/api/test.html`), PowerShell 5.1 không mở rộng wildcard `*` cho lệnh native nên `node --test .agents/scripts/*.test.js` phụ thuộc vào tính năng nhận glob pattern của Node.js `>= 21`; nên ghi rõ yêu cầu Node.js `>= 22` LTS ở phần điều kiện môi trường.

- **`[MINOR-02]` (`[Advisory Recommendations]`) — Tránh đặt ký hiệu `[NEW]`/`[MODIFY]`/`[DELETE]` cùng đường dẫn gộp trong bảng Mục 5.2**:
  - Mục 5.1 liệt kê đủ từng đường dẫn đơn lẻ, còn Mục 5.2 dùng biểu thức gộp `{...}` và `00..06` cạnh thẻ `[NEW]`/`[MODIFY]`. Nên bỏ thẻ `[NEW]`/`[MODIFY]`/`[DELETE]` khỏi bảng Mục 5.2 (chỉ giữ ở Mục 5.1) để `plan-scope.js` có một nguồn duy nhất sạch sẽ.

#### 3. Mental Simulation Verification Matrix

| Kịch bản | Status | Evidence Type | Chi tiết kiểm chứng |
| :--- | :---: | :---: | :--- |
| **S1: Cold-start & Build (Gradle / KSP / ktlint)** | `FAIL` | `[CMD]`, `[SRC]`, `[URL]` | Baseline hiện tại: `.\gradlew.bat compileDebugKotlin` đạt `BUILD SUCCESSFUL in 27s` (`exit 0`); 3 suite Node.js hiện có pass 59/59 (`exit 0`). Stack ở `build.gradle.kts:3-10`, `app/build.gradle.kts:22-185`, `gradle-wrapper.properties:3` khớp với Verified Versions Table. Tuy nhiên S1 `FAIL` ở thiết kế công cụ verify của plan (`[BLOCKER-02]`: `verify-plan.mjs` thiếu định nghĩa 7 tiêu đề H2 & `CRITIC_TRIGGER_RE`, có nguy cơ fail ngay trên chính plan này; `[MAJOR-04]`: sai baseline `always_on` `19.622` vs `~15.600`). |
| **S2: Lifecycle & Teardown** | `PASS` | `[SRC]` | Kế hoạch không chạm mã nguồn Kotlin/Android (`app/src/main/` giữ nguyên `TtsService`, `DownloadService`, `WebViewContentLoader`). Ở tầng Node.js, quá trình chuyển tiếp `.agents/hooks.json` (Mục 3.1.2) tạo module mới trước khi trỏ hook và xử lý `--event post` trả `{}`; các test dùng thư mục tạm đều dọn trong `finally` (`D:\Shiftly\.agents\scripts\verify-scripts.test.js:183,280,440`). |
| **S3: Database & Temporal Logic** | `PASS` | `[SRC]` | Không thay đổi Room schema (`AppDatabase.kt:22` giữ `version = 9`, `exportSchema = true`, `MIGRATION_5_6..8_9`) hay `SettingsDataStore.kt:22-51`. |
| **S4: Cross-Task State Flow (Soi Code Thực Tế)** | `FAIL` | `[SRC]`, `[CMD]` | Đã kiểm chứng trực tiếp trên mã nguồn AppTruyen và `D:\Shiftly`. Phát hiện các đứt gãy hợp đồng: (1) cấu trúc 1 H2 `## Technical Plan` vs 10 H2 trong `verify-plan.mjs` / `plan-scope.js` (`[BLOCKER-02]`); (2) `command-policy.js` chặn `;`/`|` mâu thuẫn với `02-quality.md`/`04-scraping.md`/`allowlist.md` và bỏ `:app:compileDebugKotlin` (`[MAJOR-01]`); (3) `ui/theme/*.kt` bao gồm `ThemeViewModel.kt` (`[MAJOR-03]`). |
| **S5: Security & Privacy Boundary** | `FAIL` | `[SRC]`, `[ADV]` | Phát hiện hồi quy nghiêm trọng: (1) cửa hậu mở khóa 1 bước qua `In Progress` và mất khóa `[APPROVED_PLAN_LOCKED]` sau duyệt (`[BLOCKER-01]`, đối chiếu `plan-approval.js:116-123,571-715` và `docs/lessons-learned.md:33-42`); (2) thiếu `.gemini/**`, `*.pfx`/`*.der`, `id_*`, mất `realpathSync.native` chống symlink, và thiếu thứ tự chặn secret ngoài repo trước `isPathOutsideRepo` (`[MAJOR-02]`); (3) mất `GIT_SAFE_FLAGS` và `--tests` arg check (`[MAJOR-01]`). |
| **S6: External Resilience** | `PASS` | `[SRC]` | Danh sách `ACTIVE_SOURCE_HOSTS` (dòng 260) khớp chính xác 2 nguồn hoạt động tại `SsTruyenScraper.kt:30-48` (`sstruyen.pics`, `api.sstruyen.pics`, `file.sstruyen.pics`), `WikidichScraper.kt:40` (`wikicv.org`), `ScraperModule.kt:21-25`, đồng bộ với việc chặn `tangthuvien.org` tại `CoilImageInterceptor.kt:59-61` và `WebViewContentLoader.kt:37-44`. |
| **Domain: Open Inquiry (AppTruyen)** | `FAIL` | `[SRC]` | Kế hoạch sửa đúng các doc drift (`AGENTS.md:3`, `planner/agent.md:20`, `apptruyen-investigate/SKILL.md:20,66`, broken link `docs/lessons-learned.md:3`, `docs/contributing.md:50-51`, `docs/architecture.md:188`), bảo toàn 19 official Android skills và 24 plan lịch sử. Tuy nhiên `FAIL` do `ThemeViewModel.kt` (`app/src/main/java/com/personal/apptruyen/ui/theme/ThemeViewModel.kt:20-35`) bị gộp vào `ui/theme/*.kt` của Fast-Track và `verify-plan.mjs` thiếu `CRITIC_TRIGGER_RE` cho vùng nhạy cảm đặc thù AppTruyen (`[MAJOR-03]`, `[BLOCKER-02]`). |

#### 4. Claim Verification

- **Xác minh đối chiếu thực tế trên `d:\AppTruyen` (`[SRC]`, `[CMD]`)**:
  - `.agents/hooks.json:6`: Xác nhận `PreToolUse` matcher chỉ có `write_to_file|write_file|replace_file_content|edit_file|multi_replace_file_content|run_command` — đúng là đang thiếu `read_file|view_file`.
  - `package.json:1-7` vs `.agents/scripts/package.json:1-5`: Xác nhận root `package.json` thiếu `"type": "module"`, nên proxy gốc dùng đuôi `.mjs` (`scripts/code-freeze-guard.mjs`) là đúng kỹ thuật.
  - `docs/lessons-learned.md:3`: Xác nhận liên kết hỏng `../.agents/workflows/post-fix.md`; `docs/architecture.md:188-190`, `docs/contributing.md:50-51`, `AGENTS.md:3`, `planner/agent.md:20`, `apptruyen-investigate/SKILL.md:20,66` đều xác nhận tồn tại doc drift đúng như plan nêu.
  - `[CMD]` Đo kích thước 4 file `always_on` hiện tại: `00-core.md` (`5.463`), `02-quality.md` (`5.287`), `05-plan-review.md` (`6.464`), `06-docs.md` (`2.408`), tổng = `19.622` ký tự (không phải `~15.600` như plan ghi ở dòng 19 & 67).
  - `[CMD]` Kiểm tra liên kết Markdown trong 24 file `docs/plans/*.md`, `docs/specs/*.md` và `docs/*.md`: không phát hiện broken relative link nào ngoài `docs/lessons-learned.md:3`.
  - `[SRC]` Kiểm tra `app/src/main/java/com/personal/apptruyen/ui/theme/` & `app/src/main/res/`: tồn tại `ui/theme/ThemeViewModel.kt:20-35` là `@HiltViewModel` dùng `DataStore`, và `app/src/main/res/values/strings.xml` chỉ có 1 locale tiếng Việt (nên loại bỏ `verify-i18n.mjs` khỏi scope là đúng).
- **Xác minh trực tuyến (`[URL]`)**:
  - Node.js `node:test` (`https://nodejs.org/api/test.html`, tìm kiếm 2026-12-08): hỗ trợ nhận trực tiếp glob argument từ Node.js v21+, phù hợp cho lệnh `node --test .agents/scripts/*.test.js` trong Windows PowerShell 5.1 (nơi shell không mở rộng `*` cho lệnh native) và trên CI Node 24 (`actions/setup-node@v4`/`@v5`).
  - Antigravity Customizations (`agy-customizations/SKILL.md`, `docs/hooks.md`, `docs/rules.md`, `https://antigravity.google`): xác nhận schema `PreToolUse` với `toolCall.name`, `toolCall.args`, `workspacePaths`, `artifactDirectoryPath`, `cwd` của hook process nằm tại thư mục chứa `hooks.json` (`.agents/`), và giới hạn native `24,000 bytes/file`, `20,000 tokens` aggregate rules budget.

#### 5. Adversarial Timelines

```text
Cơ chế 1 (S5 / TOCTOU — Tự mở khóa qua In Progress do xóa plan-approval.js):
T1: Repo đang đóng băng; docs/plans/2026-12-09-feature-implementation-plan.md có header "> **Trạng thái**: Ready for Review" (chưa có reviewer duyệt).
T2: Agent gọi edit_file sửa dòng header từ "> **Trạng thái**: Ready for Review" thành "> **Trạng thái**: In Progress".
T3: PreToolUse gọi evaluateToolEvent -> containsPreApprovedMarkers chỉ kiểm tra "Approved" và "[PLAN_APPROVED]" (trả false) -> isDocsOrArtifactPath("docs/plans/...") trả về "allow". Ở lượt gọi tiếp theo, getLatestPlanState coi "In Progress" là unlocking -> mở khóa ghi vào các file trong ## Technical Plan.
Kết cục: Bypass toàn bộ quy trình review và Code Freeze Guard trong 1 bước -> LỖI ([BLOCKER-01]).
```

```text
Cơ chế 2 (S5 / TOCTOU — Bypass Plan Scope Guard sau khi plan được duyệt):
T1: Plan hợp lệ đã ở trạng thái "Approved" và chỉ khai báo "[MODIFY] app/.../HomeScreen.kt".
T2: Agent gọi edit_file chèn thêm "- [MODIFY] app/.../StoryRepository.kt" vào mục 5.1 của chính file plan đang "Approved" (không chứa từ khóa "Approved").
T3: Do không còn khóa [APPROVED_PLAN_LOCKED], containsPreApprovedMarkers trả false -> isDocsOrArtifactPath cho phép sửa file plan ("allow"). Lượt tiếp theo, agent ghi vào StoryRepository.kt -> plan-scope.js đọc lại ## Technical Plan thấy có StoryRepository.kt -> "allow".
Kết cục: Plan Scope Guard bị vô hiệu hóa hoàn toàn sau phê duyệt -> LỖI ([BLOCKER-01]).
```

```text
Cơ chế 3 (S5 / Path & Symlink — Đọc secret ngoài repo và symlink nội bộ):
T1: Tồn tại symlink/junction "docs/leak.md" trỏ tới "../keystore.properties" hoặc agent gọi read_file với "../outside/.env".
T2: normalizeRepoPath kiểu TaktWake chỉ dùng path.posix.normalize (không gọi fs.realpathSync.native); đồng thời nếu nhánh READ_TOOLS kiểm tra isPathOutsideRepo trước isSecretPath, "../outside/.env" rơi vào "ask" thay vì "deny" (trái TC-01).
T3: Symlink "docs/leak.md" vượt qua isDocsOrArtifactPath ("allow") hoặc "../outside/.env" trả "ask" thay vì "deny".
Kết cục: Rò rỉ khả năng đọc/ghi qua symlink và sai hợp đồng TC-01 -> LỖI ([MAJOR-02]).
```

```text
Cơ chế 4 (S3 / Đồng thời & Chuyển tiếp Hook Bước 2):
T1: Trong Bước 2 triển khai, .agents/scripts/code-freeze-guard.js được cập nhật sang kiến trúc mới trong khi .agents/hooks.json cũ vẫn trỏ `node scripts/code-freeze-guard.js --event pre` và `PostToolUse --event post`.
T2: Hai tool call ghi plan chạy gần nhau khi cơ chế `.pending-plan-writes.json` (`CONCURRENT_PLAN_WRITE`) đã bị gỡ bỏ theo mô hình TaktWake.
T3: Nhánh CLI fallback xử lý được `--event post` trả `{}` (không làm vỡ hook ở khoảnh khắc chuyển tiếp), nhưng nếu hai ghi đồng thời vào cùng file plan xảy ra thì không còn lock tầng file như `plan-approval.js:783-871`.
Kết cục: Chuyển tiếp hook ổn nếu có CLI fallback, nhưng cần ghi rõ hợp đồng `--event` trong Caller-First Design Sketch và lưu ý sự đánh đổi khi bỏ pending-write lock -> CẦN BỔ SUNG ([MAJOR-04]).
```

#### 6. Commands Executed

1. `node .agents/scripts/plan-approval.js status; node --test .agents/scripts/code-freeze-guard.test.js; node --test .agents/scripts/plan-approval.test.js; node --test .agents/scripts/review-run.test.js; git status` — **Exit code: `0`** (`plan-approval.js status`: `approved: false`, 24/24 plan cũ `Completed`/`Superseded`, `blockingPlans`: plan hiện tại `Ready for Review`; Node tests: 36 + 13 + 10 = 59/59 pass).
2. `Get-ChildItem -Path .agents -Recurse -Name; Get-ChildItem -Path docs -Recurse -Name; .\gradlew.bat compileDebugKotlin 2>&1 | Select-String "BUILD|FAIL|error"` — **Exit code: `0`** (`BUILD SUCCESSFUL in 27s`; xác nhận 19 official Android skills + 4 internal skills + 24 historical plans).
3. `Get-ChildItem -Path app\src\main\java\com\personal\apptruyen -Recurse -Name; Test-Path scripts` — **Exit code: `0`** (xác nhận vị trí `ui\theme\ThemeViewModel.kt`, `data\remote\auth\`, `data\remote\cookie\`, và `scripts` hiện chưa tồn tại `False`).
4. `Select-String -Path docs\architecture.md -Pattern "\]\("; Select-String -Path docs\progress.md -Pattern "\]\("; Select-String -Path docs\changelog.md -Pattern "\]\("; Select-String -Path docs\contributing.md -Pattern "\]\("; Select-String -Path docs\scraping.md -Pattern "\]\("; Select-String -Path docs\lessons-learned.md -Pattern "\]\("; Select-String -Path docs\scraping_lacatruyen_decryption.md -Pattern "\]\("` — **Exit code: `0`** (xác nhận `docs\lessons-learned.md:3` trỏ `../.agents/workflows/post-fix.md`).
5. `Select-String -Path docs\plans\README.md -Pattern "\]\("; Select-String -Path docs\specs\2026-10-11-source-login-wikidich-design.md -Pattern "\]\("; Select-String -Path docs\scraping_lacatruyen_decryption.md -Pattern "\]\("; Select-String -Path .agents\README.md -Pattern "\]\("` — **Exit code: `0`**.
6. `(Get-Content .agents\rules\00-core.md -Raw).Length; (Get-Content .agents\rules\02-quality.md -Raw).Length; (Get-Content .agents\rules\05-plan-review.md -Raw).Length; (Get-Content .agents\rules\06-docs.md -Raw).Length; Select-String -Path docs\lessons-learned.md -Pattern "workflows"; Select-String -Path docs\architecture.md -Pattern "workflows"` — **Exit code: `0`** (`00-core`: `5463`, `02-quality`: `5287`, `05-plan-review`: `6464`, `06-docs`: `2408`, tổng `19622`; `docs\architecture.md:188` chứa `workflows/`).
7. `Select-String -Path <12 plans đầu trong docs\plans\> -Pattern "\]\("` — **Exit code: `0`** (0 broken relative links).
8. `Select-String -Path <12 plans còn lại trong docs\plans\> -Pattern "\]\("` — **Exit code: `0`** (0 broken relative links).
9. `Get-ChildItem -Path app\src\main\res -Recurse -Name` — **Exit code: `0`** (xác nhận chỉ có `values\strings.xml`).

**Kết luận**: [CHANGES_REQUESTED] · BLOCKER 2 · MAJOR 4

### Audit Run 2

[REVIEWER_MODEL: gemini-4-argon]

- **Ngày**: 2026-12-08
- **Đối tượng thẩm định**: Revision 2 (Fallback Lead Architecture Reviewer kích hoạt theo `.agents/rules/05-plan-review.md` §3.2).

#### 1. Kiểm Chứng Lỗi Cũ (Từ Audit Run 1)

| Mã lỗi cũ | Trạng thái | Bằng chứng đối chiếu trên Revision 2 & mã nguồn thật (`[SRC]` / `[CMD]`) |
| :--- | :---: | :--- |
| **`[BLOCKER-01]`** | `SỬA MỘT PHẦN` | Revision 2 đã khôi phục điều kiện kép `Approved` + `[PLAN_APPROVED]` (loại `In Progress` khỏi `isUnlocking`), `[APPROVED_PLAN_LOCKED]`, `parsePlanHeader` ngay sau H1, quét mọi plan trong `docs/plans/`, và `containsPreApprovedMarkers` chặn `In Progress` (dòng 36–40, 268–283, 359–361). Tuy nhiên, cơ chế gating Critic Pass mới thêm ở dòng 281 phát sinh regression tại `!/CRITIC_VERDICT:\s*AGREE/i.test(written)` (nêu ở `[MAJOR-01]` mới). |
| **`[BLOCKER-02]`** | `ĐÃ SỬA` | Chốt rõ template mới 10 H2 chuẩn TaktWake tách biệt với plan lịch sử/chuyển tiếp; định nghĩa tường minh 7 `REQUIRED_SECTIONS` và `CRITIC_TRIGGER_RE` theo domain AppTruyen trong `verify-plan.mjs` (dòng 106–109, 269–270, 309–319); thu hẹp `parseTechnicalPlanFiles` chỉ lấy bullet ở Mục 5.1 và bỏ thẻ `[NEW]/[MODIFY]/[DELETE]` khỏi bảng Mục 5.2 (dòng 154–225, 275). |
| **`[MAJOR-01]`** | `SỬA MỘT PHẦN` | Đã khôi phục `tokenizeCommand`, `[NON_ASCII_COMMAND]`, tách `;` cấp cao nhất, `SAFE_SUFFIXES`, `GIT_SAFE_FLAGS` + `isSafeGitOperand`, và `gradleTokenMatcher` (`:app:` + kiểm tra đối số cờ) tại dòng 287–299 & TC-09 (dòng 363). Tuy nhiên, giữ nguyên `tokenizeCommand` từ `.agents/scripts/code-freeze-guard.js:362` (không cho phép `*` trong unquoted token) làm gãy chính lệnh `node --test .agents/scripts/*.test.js` (nêu ở `[BLOCKER-02]` mới). |
| **`[MAJOR-02]`** | `SỬA MỘT PHẦN` | Đã bổ sung `fs.realpathSync.native`, `*.pfx`/`*.der`/`id_*`, `src/testDebug/`, `.claude/**`, `CLAUDE*.md`, `.mcp.json`, `scripts/*.m?js`, cố định `ARTIFACT_ROOT`, và đặt secret trước `isPathOutsideRepo` (dòng 254–261, 355–357). Tuy nhiên, việc đưa `.gemini/**` vào `isSecretPath` (dòng 259) đồng thời chạy `isSecretPath` trước `isPathOutsideRepo` / `isAntigravityArtifact` khiến chính `ARTIFACT_ROOT` bị chặn `deny` (nêu ở `[BLOCKER-01]` mới). |
| **`[MAJOR-03]`** | `ĐÃ SỬA` | Đã loại trừ `*ViewModel.kt`, `*State*.kt`, `*Intent*.kt` (bảo vệ `app/src/main/java/com/personal/apptruyen/ui/theme/ThemeViewModel.kt:20-35`) khỏi Fast-Track, quét cả `targetText` lẫn `replacementText`, chặn `allowMultiple`/đa khớp, và đặc tả `existsExactCase` kiểm tra mọi segment thư mục + tên file từ `repoRoot` (dòng 134, 258, 262–265, 322, 362, 398). |
| **`[MAJOR-04]`** | `ĐÃ SỬA` | Đã cập nhật đúng baseline `always_on` là `19.622` ký tự (khớp `[CMD]` Run 1), bổ sung hợp đồng CLI fallback `--event pre`/`--event post` cho Bước 2 và giải trình đánh đổi bỏ `.pending-plan-writes.json` (dòng 19, 72, 100–103, 304–307, 366). Phần lỗi logic mới trong gating Critic Pass tách sang `[MAJOR-01]` mới. |
| **`[MINOR-01]`** | `ĐÃ SỬA` | Đã đồng bộ `actions/checkout@v5` + `actions/setup-node@v5` (`node-version: 24`) và ghi rõ yêu cầu Node `>= 22` LTS cho glob `node --test` trên PowerShell 5.1 (dòng 48, 112–113, 147, 345). |
| **`[MINOR-02]`** | `ĐÃ SỬA` | Đã bỏ thẻ `[NEW]`/`[MODIFY]`/`[DELETE]` khỏi bảng Mục 5.2 và định danh Mục 5.1 là nguồn duy nhất cho `plan-scope.js` (dòng 154–225). |

#### 2. Phát Hiện Mới (Fresh Findings & Regression Check)

- **`[BLOCKER-01]` — Xung đột nội tại giữa `isSecretPath` (chứa `.gemini/**`) và `ARTIFACT_ROOT` (`~/.gemini/antigravity/brain`) làm chặn `deny` chính artifact Antigravity**:
  - **Bằng chứng (`[SRC]`, `[ADV]`)**:
    1. Revision 2 dòng 254 cố định `ARTIFACT_ROOT = path.resolve(os.homedir(), ".gemini/antigravity/brain")` (trên Windows là `C:\Users\<user>\.gemini\antigravity\brain`), dòng 259 đưa **`.gemini/**`** vào **Priority 1 (NEVER exempted)** của `isSecretPath(rawOrRelPath)`, và TC-01 (dòng 355) quy định: `kiểm tra secret trước isPathOutsideRepo sau realpathSync.native`.
    2. Đối chiếu `[SRC]` `.agents/scripts/code-freeze-guard.js:147-157, 822-840`: code hiện tại của AppTruyen không đưa `.gemini/` vào `SECRET_PATH_PATTERNS`, mà chỉ kiểm tra `relative.includes('.gemini/')` **sau** khi `relative === null` đã xử lý xong nhánh `isAntigravityArtifact(input.targetFile)`.
    3. Nếu triển khai đúng như Revision 2 dòng 259 & 355 (kiểm tra `isSecretPath` chứa `.gemini/**` trước `isPathOutsideRepo` và trước `isAntigravityArtifact`), mọi đường dẫn artifact hợp lệ như `C:\Users\wyemh\.gemini\antigravity\brain\conv\plan.md` đều khớp `.gemini/**` và lập tức bị `deny` cứng — phá vỡ hoàn toàn `TC-02` (dòng 356) và chặn luôn khả năng đọc/ghi artifact của Antigravity.
  - **Hướng khắc phục bắt buộc**: Tách rõ thứ tự trong `evaluateToolEvent` / `isSecretPath`: sau `hasUnsafeWindowsPathQuirks` và `realpathSync.native`, kiểm tra các secret thực sự (`.ssh/**`, `.git/**`, `.env*`, `local.properties`, `keystore*`, `*.jks`/`*.key`/`*.pem`/`*.p12`/`*.pfx`/`*.der`, `id_*`, `adbkey*`, `google-services.json`, `.gradle/gradle.properties`) → cho phép `isAntigravityArtifact(rawPath)` (trong `ARTIFACT_ROOT` cố định, bảo đảm đường dẫn bên trong `ARTIFACT_ROOT` cũng không chứa secret trên) → rồi mới chặn mọi `.gemini/**` còn lại (trong repo hoặc ngoài `ARTIFACT_ROOT`) là `deny`/`ask`.

- **`[BLOCKER-02]` — Regression trong `command-policy.js`: `tokenizeCommand` hiện tại cấm ký tự `*`, làm gãy chính lệnh `node --test .agents/scripts/*.test.js`**:
  - **Bằng chứng (`[SRC]`)**:
    1. Revision 2 dòng 294, 297, TC-09 (dòng 363) và Bước 8 (dòng 383) vừa quy định giữ nguyên `tokenizeCommand` nghiêm ngặt của AppTruyen ở Bước 6, vừa yêu cầu `evaluateCommand` cho phép lệnh không ngoặc kép `node --test .agents/scripts/*.test.js` (và bản ghép `node --test .agents/scripts/*.test.js; node scripts/verify-docs.mjs`).
    2. Kiểm tra mã nguồn thật tại `[SRC]` `.agents/scripts/code-freeze-guard.js:359-363`: đối với unquoted token không bắt đầu bằng `https://`, `tokenizeCommand` chỉ chấp nhận regex `/^[A-Za-z0-9_./\\:=+-]+$/` (**không chứa ký tự `*`**).
    3. Kết quả khi chạy thật: chuỗi `.agents/scripts/*.test.js` không có ngoặc kép khiến `tokenizeCommand` trả về `null` ngay ở Bước 6 trước khi tới `isAllowedNodeCommand` ở Bước 7, dẫn đến `evaluateCommand` trả về `ask` (`command could not be safely tokenized`) và làm `TC-09` thất bại.
  - **Hướng khắc phục bắt buộc**: Cho phép ký tự `*` trong token unquoted của `tokenizeCommand` (hoặc chỉ riêng cho đối số glob của `node --test`), đồng thời bảo đảm `isSafeReadPath` và `isSafeGitOperand` vẫn tiếp tục từ chối mọi ký tự wildcard `[*?[\]~$]` (`code-freeze-guard.js:441`, bảo toàn test `C7` `Get-Content l*.properties`).

- **`[MAJOR-01]` — Lỗi logic `!/CRITIC_VERDICT:\s*AGREE/i.test(written)` trong `checkPlanWriteGuard` làm gãy luồng Critic Pass 2 bước & thiếu mô tả khối header bullet trong `parsePlanHeader`**:
  - **Bằng chứng (`[SRC]`, `[ADV]`)**:
    1. Tại Revision 2 dòng 281: `or [CRITIC_VERDICT_MISSING] if beforeStatus === "Awaiting Critic" and !/CRITIC_VERDICT:\s*AGREE/i.test(written)`.
    2. Khi Critic `@reviewer` ghi nhận xét chứa `CRITIC_VERDICT: AGREE` vào file plan ở lượt 1 (status vẫn là `Awaiting Critic`), rồi ở lượt 2 Orchestrator hoặc `@reviewer` gọi `edit_file`/`replace_file_content` 1 chunk chỉ sửa dòng `- **Status**: Awaiting Critic` → `- **Status**: Approved`, giá trị `written` của lượt 2 chỉ là `"- **Status**: Approved"` nên không chứa `CRITIC_VERDICT: AGREE`. Kết quả là mọi thao tác đổi header 1 chunk đều bị báo sai `[CRITIC_VERDICT_MISSING]` dù Critic đã đồng ý trên đĩa.
    3. Đồng thời, trong `parsePlanHeader` hiện tại tại `[SRC]` `.agents/scripts/plan-approval.js:48`, hàm chỉ chấp nhận khối đầu tiên bắt đầu bằng `>` (`!lines[idx].startsWith('>')`), nên ở dòng 271 cần ghi rõ `parsePlanHeader` mới phải nhận cả khối metadata bullet `- **...**` (như `- **Status**: Ready for Review` theo template mới ở dòng 107 và `D:\Shiftly\docs\plans\2026-11-27-phase-0-...md:3-6`) lẫn khối blockquote `>`.
  - **Hướng khắc phục bắt buộc**: Kiểm tra `CRITIC_VERDICT:\s*AGREE` trên nội dung kết quả sau khi ghi (`afterContent`, cụ thể trong phần sau dấu `[AWAITING_CRITIC]` cuối cùng hoặc trong `### Audit Run` cuối của `afterContent`), thay vì chỉ kiểm tra trên `written`; và chỉ rõ `parsePlanHeader` chấp nhận cả khối dòng `>` lẫn khối dòng `- **` ngay sau H1 đầu tiên.

- **`[MAJOR-02]` — Thiếu đặc tả nhánh `GRADLE_POST_APPROVAL_TASKS` trong `command-policy.js` & mâu thuẫn về `UNFROZEN_FILES` (`implementation_plan.md` / `task.md` / `walkthrough.md`) với `.agents/rules/05-plan-review.md`**:
  - **Bằng chứng (`[SRC]`)**:
    1. Trong `Caller-First Design Sketch` dòng 287 & 295, `evaluateCommand` nhận `{ isPlanApproved }`, nhưng phần mô tả Bước 7 (`gradleTokenMatcher`) chỉ nhắc `always asks assembleRelease/bundleRelease`, chưa ghi rõ nhóm `GRADLE_POST_APPROVAL_TASKS` (`ktlintFormat`, `clean`, `installDebug`) chỉ được phép khi `isPlanApproved === true` và bị `ask` khi `isPlanApproved === false` (test `L8` tại `.agents/scripts/code-freeze-guard.test.js:411-415`), và `TC-09` (dòng 363) cũng chưa bao phủ ca `ktlintFormat` khi frozen vs approved.
    2. Tại dòng 261, `isDocsOrArtifactPath(relPath)` chỉ cho phép `docs/**/*.md` (bỏ `UNFROZEN_FILES`: `implementation_plan.md`, `task.md`, `walkthrough.md` ở root đang được cho phép tại `[SRC]` `.agents/scripts/code-freeze-guard.js:29,886` và kiểm thử `P5` tại `code-freeze-guard.test.js:108-110`). Cần nêu tường minh quyết định giữ hay bỏ `UNFROZEN_FILES` ở root (nếu bỏ thì cập nhật đồng bộ `.agents/rules/05-plan-review.md` và `code-freeze-guard.test.js`).

#### 3. Mental Simulation Verification Matrix

| Kịch bản | Status | Evidence Type | Chi tiết kiểm chứng |
| :--- | :---: | :---: | :--- |
| **S1: Cold-start & Build (Gradle / KSP / ktlint)** | `FAIL` | `[SRC]`, `[CMD]`, `[URL]` | Baseline Android `compileDebugKotlin` pass (`Exit 0`, Run 1) và Node.js `>= 22` LTS hỗ trợ glob `node --test` trên PowerShell 5.1 (`https://nodejs.org/api/test.html`). Tuy nhiên S1 `FAIL` tại `[BLOCKER-02]` mới: `tokenizeCommand` (`.agents/scripts/code-freeze-guard.js:362`) chặn ký tự `*`, khiến chính lệnh `node --test .agents/scripts/*.test.js` của Bước 3, Bước 8 & `TC-09` bị hook chặn (`ask`). |
| **S2: Lifecycle & Teardown** | `PASS` | `[SRC]` | Kế hoạch không đụng mã nguồn Kotlin runtime (`app/src/main/`); cơ chế chuyển tiếp CLI `--event pre`/`--event post` ở Bước 2 (dòng 100–102, 304–307) và dọn thư mục tạm trong `finally` ở các bộ test đáp ứng vòng đời đóng/mở hook. |
| **S3: Database & Temporal Logic** | `PASS` | `[SRC]` | Không thay đổi `AppDatabase.kt:22` (`version = 9`, `exportSchema = true`) hay `SettingsDataStore.kt:22-51`. |
| **S4: Cross-Task State Flow (Soi Code Thực Tế)** | `FAIL` | `[SRC]`, `[ADV]` | Cấu trúc template 10 H2 mới & tương thích 24 plan cũ (`[BLOCKER-02]` Run 1) đã được giải quyết rõ ràng, và `ThemeViewModel.kt:20-35` đã được loại khỏi Fast-Track. Tuy nhiên S4 `FAIL` ở luồng trạng thái Critic Pass (`[MAJOR-01]` mới: `test(written)` chặn nhầm đổi header 1 chunk `Awaiting Critic → Approved`) và thiếu chốt `GRADLE_POST_APPROVAL_TASKS` / `UNFROZEN_FILES` (`[MAJOR-02]` mới). |
| **S5: Security & Privacy Boundary** | `FAIL` | `[SRC]`, `[ADV]` | Lỗ hổng `In Progress` và `[APPROVED_PLAN_LOCKED]` của Run 1 đã được vá. Tuy nhiên S5 `FAIL` do xung đột thứ tự `.gemini/**` trong `isSecretPath` vs `ARTIFACT_ROOT` (`[BLOCKER-01]` mới: mọi artifact trong `~/.gemini/antigravity/brain/` bị `deny` cứng). |
| **S6: External Resilience** | `PASS` | `[SRC]` | `ACTIVE_SOURCE_HOSTS` (dòng 286) khớp chính xác `SsTruyenScraper.kt:30-48`, `WikidichScraper.kt:40`, `ScraperModule.kt:21-25`, và giữ tách biệt với danh sách chặn `tangthuvien.org` tại `CoilImageInterceptor.kt:59-61`. |
| **Domain: Open Inquiry (AppTruyen)** | `PASS` | `[SRC]` | `ThemeViewModel.kt` đã được loại khỏi Fast-Track; `verify-plan.mjs` đã có `REQUIRED_SECTIONS` và `CRITIC_TRIGGER_RE` theo đúng domain AppTruyen (`AppDatabase`, `BaseScraper`, `ScraperModule`, `TtsService`, `DownloadService`, `BackupRepository`, `data/remote/cookie|auth`). |

#### 4. Claim Verification

- **Kiểm chứng mã nguồn thật (`[SRC]`)**:
  - `.agents/scripts/code-freeze-guard.js:359-363`: Xác nhận regex unquoted token `/^[A-Za-z0-9_./\\:=+-]+$/` không chứa `*`, nên `node --test .agents/scripts/*.test.js` sẽ trả `tokenizeCommand === null` nếu không mở `*` (trong khi `isSafeReadPath` ở dòng 441 mới là nơi chặn wildcard đọc file).
  - `.agents/scripts/code-freeze-guard.js:23,147-157,822-828`: Xác nhận `ARTIFACT_ROOT` nằm dưới `.gemini/antigravity/brain`, và code hiện tại không đặt `.gemini/` vào `SECRET_PATH_PATTERNS` mà chỉ kiểm tra `relative.includes('.gemini/')` sau nhánh `isAntigravityArtifact`.
  - `.agents/scripts/plan-approval.js:48`: Xác nhận `parsePlanHeader` hiện tại đòi `!lines[idx].startsWith('>')` nên cần mở rộng cho `- **Status**:` ở template mới.
  - `.agents/scripts/code-freeze-guard.js:29,52,886` & `.agents/scripts/code-freeze-guard.test.js:108-110,411-415`: Xác nhận tồn tại `UNFROZEN_FILES` (`implementation_plan.md`, `task.md`, `walkthrough.md`) và `GRADLE_POST_APPROVAL_TASKS` (`ktlintFormat`, `clean`, `installDebug`).
- **Kiểm chứng lệnh (`[CMD]`)**:
  - `node .agents/scripts/plan-approval.js status --plan docs/plans/2026-12-08-adopt-taktwake-governance-implementation-plan.md` trả `Exit 0` (`status: "Ready for Review"`, `approved: false`, `tagLast: false`, `closed: false`).

#### 5. Adversarial Timelines

```text
Cơ chế 1 (S5 / Path Ordering — Artifact Antigravity hợp lệ bị deny vì .gemini/** trong isSecretPath):
T1: Agent gọi write_file tới C:\Users\wyemh\.gemini\antigravity\brain\conv-1\implementation_plan.md (hoặc read_file đọc file artifact đó).
T2: evaluateToolEvent chạy theo TC-01 dòng 355 (kiểm tra isSecretPath trước isPathOutsideRepo và trước isAntigravityArtifact).
T3: Đường dẫn chứa "/.gemini/" khớp quy tắc Priority 1 ".gemini/**" trong isSecretPath (dòng 259) -> trả về { decision: "deny" } trước khi tới isAntigravityArtifact.
Kết cục: Mọi thao tác đọc/ghi Antigravity brain artifacts bị chặn cứng -> LỖI ([BLOCKER-01]).
```

```text
Cơ chế 2 (S1 / Shell Tokenization — Lệnh node --test .agents/scripts/*.test.js tự chặn bởi tokenizeCommand):
T1: Sau Bước 1–3, người triển khai hoặc agent chạy `node --test .agents/scripts/*.test.js` theo đúng Bước 8 (dòng 383) và TC-09 (dòng 363).
T2: evaluateCommand tách ';' (1 segment), bỏ SAFE_SUFFIXES, rồi gọi tokenizeCommand(base) tại Bước 6 (dòng 294).
T3: Token `.agents/scripts/*.test.js` không có ngoặc kép, không bắt đầu bằng `https://`, và chứa ký tự `*` -> không khớp `/^[A-Za-z0-9_./\\:=+-]+$/` -> tokenizeCommand trả null -> evaluateCommand trả { decision: "ask", reason: "command could not be safely tokenized" }.
Kết cục: Lệnh kiểm thử chuẩn của governance bị hook chặn và TC-09 fail -> LỖI ([BLOCKER-02]).
```

```text
Cơ chế 3 (S4 / Critic Pass 2 bước — Đổi header 1 chunk sau khi Critic ghi CRITIC_VERDICT: AGREE bị gắn [CRITIC_VERDICT_MISSING]):
T1: Plan chạm AppDatabase.kt đã ở trạng thái "Awaiting Critic"; Critic @reviewer append "### Audit Run 2\n...\nCRITIC_VERDICT: AGREE" vào cuối file plan.
T2: Lượt tiếp theo, Orchestrator hoặc Critic dùng edit_file/replace_file_content 1 chunk chỉ sửa dòng "- **Status**: Awaiting Critic" thành "- **Status**: Approved".
T3: checkPlanWriteGuard (dòng 281) kiểm tra `!/CRITIC_VERDICT:\s*AGREE/i.test(written)` trên `written` (chỉ là chuỗi "- **Status**: Approved") -> trả true -> chặn kèm [CRITIC_VERDICT_MISSING] dù file trên đĩa đã có CRITIC_VERDICT: AGREE.
Kết cục: Quy trình đổi header 1 chunk sau Critic Pass bị kẹt lỗi giả -> LỖI ([MAJOR-01]).
```

#### 6. Commands Executed

1. `node .agents/scripts/plan-approval.js status --plan docs/plans/2026-12-08-adopt-taktwake-governance-implementation-plan.md` — **Exit code: `0`** (`approved: false`, `status: "Ready for Review"`, `blockingPlans: [docs/plans/2026-12-08-adopt-taktwake-governance-implementation-plan.md]`).

**Kết luận**: [CHANGES_REQUESTED] · BLOCKER 2 · MAJOR 2

---

### Audit Run 3

- `[REVIEWER_MODEL: gemini-4-argon]`
- **Ngày**: 2026-12-08
- **Revision được review**: Revision 3

#### 1. Kiểm Chứng Lỗi Cũ (Từ Audit Run 2)

| Mã lỗi (Run 2) | Trạng thái | Bằng chứng `[SRC]` / `[CMD]` & Kiểm chứng Revision 3 |
|---|---|---|
| `[BLOCKER-01]` Thứ tự `isSecretPath` vs `ARTIFACT_ROOT` khiến `.gemini/**` khóa nhầm artifact dir | **ĐÃ SỬA** | `[SRC]` Code hiện tại `.agents/scripts/code-freeze-guard.js:23,147-157,822-840` đã tách `SECRET_PATH_PATTERNS` khỏi `.gemini/` và kiểm tra `ARTIFACT_ROOT` trước khi chặn `.gemini/`. Revision 3 (dòng `42, 212, 254-278`, `TC-01`/`TC-02` dòng `376-377`, `R6` dòng `436`) đồng bộ đúng thứ tự đánh giá trong `guard-paths.js`: `isSecretPath` không chứa `.gemini/**`, còn `isGeminiInternalPath` chỉ chạy sau `isInsideArtifactRoot` / `isAntigravityArtifact`. |
| `[BLOCKER-02]` `tokenizeCommand` chặn `*` làm vỡ lệnh test `node --test .agents/scripts/*.test.js` | **ĐÃ SỬA** | `[SRC]` Code hiện tại `.agents/scripts/code-freeze-guard.js:359-363` dùng regex `/^[A-Za-z0-9_./\\:=+-]+$/` (dòng `362`) chưa cho `*`, trong khi `isSafeReadPath` (dòng `439-468`) vẫn cần chặn wildcard đường dẫn đọc. Revision 3 (dòng `314-320`, `TC-09` dòng `384`) cho phép `*` trong token unquoted non-URL của `tokenizeCommand` (`/^[A-Za-z0-9_./\\:=+*-]+$/`), đồng thời giữ nguyên chặn wildcard `[*?[\]~$]` tại `isSafeReadPath`, `isSafeGitOperand` và `CURL_URL_RE`; `[URL]` `https://nodejs.org/api/test.html` xác nhận `node --test` hỗ trợ glob từ Node.js v21+. |
| `[MAJOR-01]` `!/CRITIC_VERDICT:\s*AGREE/i.test(written)` chặn nhầm bước lật header `Approved` & `parsePlanHeader` lệch format metadata | **ĐÃ SỬA** | `[SRC]` Code hiện tại `.agents/scripts/plan-approval.js:48` yêu cầu prefix `>`, còn `detectApprovalTransition` (dòng `571-715`) cần hỗ trợ quy trình 2 bước. Revision 3 (dòng `214, 283, 289-301`, `TC-07` dòng `382`) mở rộng `parsePlanHeader` chấp nhận cả blockquote `>` và danh sách `- ` liền sau tiêu đề H1 đầu tiên; `checkPlanWriteGuard` mô phỏng `afterContent` và kiểm tra phần đuôi sau marker `[AWAITING_CRITIC]` hoặc `### Audit Run` cuối cùng với `/^CRITIC_VERDICT:\s*AGREE\b/im`. |
| `[MAJOR-02]` Thiếu `GRADLE_POST_APPROVAL_TASKS` & mâu thuẫn `UNFROZEN_FILES` | **ĐÃ SỬA** | `[SRC]` Code hiện tại `.agents/scripts/code-freeze-guard.js:29,52,886` và `.agents/scripts/code-freeze-guard.test.js:411-415` có `UNFROZEN_FILES` ở root và phân biệt task sau duyệt (`ktlintFormat`, `clean`, `installDebug`) với `assembleRelease`. Revision 3 (dòng `42-43, 212-213, 265, 305-306, 316`, `TC-02` dòng `377`, `TC-09` dòng `384`) khôi phục `GRADLE_POST_APPROVAL_TASKS = Set(["ktlintFormat", "clean", "installDebug"])` phụ thuộc `isPlanApproved`, giữ `assembleRelease`/`bundleRelease` luôn hỏi, và loại bỏ `UNFROZEN_FILES` ở root để thống nhất theo `docs/**/*.md` + `ARTIFACT_ROOT` và quy tắc `.agents/rules/05-plan-review.md`. |

#### 2. Phát Hiện Mới (Fresh Findings & Regression Check)

Không phát hiện lỗi `[BLOCKER]`, `[MAJOR]` hay `[MINOR]` mới trên Revision 3 (Anti-Anchoring check):
- **Kiểm tra regression từ 4 bản sửa**:
  - Việc mở `*` trong `tokenizeCommand` (`command-policy.js`, Revision 3 dòng `314-320`) không làm yếu `READ_TOOLS` hay Git read-only vì `isSafeReadPath`, `isSafeGitOperand` và `CURL_URL_RE` vẫn từ chối ký tự wildcard `[*?[\]~$]`.
  - Việc kiểm tra `afterContent` sau marker `[AWAITING_CRITIC]` / `### Audit Run` cuối trong `plan-scope.js` (Revision 3 dòng `289-301`) vừa cho phép chuyển trạng thái header trong bước riêng sau khi đã có `CRITIC_VERDICT: AGREE`, vừa chặn trường hợp sửa `## Technical Plan` sau khi đã đạt trạng thái mở khóa.
- **Kiểm tra mâu thuẫn nội tại & ranh giới codebase thật**:
  - Kiểm tra `package.json` ở root vs `.agents/scripts/package.json`, `hooks.json` (`.agents/hooks.json:6,22`), `AGENTS.md:3`, `docs/lessons-learned.md:3`, `.agents/agents/planner/agent.md:20`, `.agents/skills/apptruyen-investigate/SKILL.md:20,66` — các giả định trong plan khớp với code hiện hành.

#### 3. Mental Simulation Verification Matrix

| Kịch bản | Trạng thái | Evidence Type | Chi tiết kiểm chứng |
|---|---|---|---|
| **S1 — Happy Path & Architecture** | `PASS` | `[SRC]`, `[CMD]` | Tách module `guard-paths.js`, `command-policy.js`, `plan-scope.js` giữ ranh giới sạch cho `.agents/scripts/`, không chạm layer `app/` (`Screen -> ViewModel -> Repository -> Scraper \| Room`). Baseline `.\gradlew.bat compileDebugKotlin` và `node --test` đạt exit `0`. |
| **S2 — Error Path & Vietnamese UI / Governance** | `PASS` | `[SRC]` | Các nhánh chặn/hỏi trong `guard-paths.js`, `command-policy.js`, `plan-scope.js` trả mã lý do chuẩn và thông báo tiếng Việt rõ ràng; không có `catch` nuốt lỗi im lặng. |
| **S3 — Lifecycle & State Transitions** | `PASS` | `[SRC]`, `[CMD]` | Quy trình 2 bước (`Ready for Review` -> `[AWAITING_CRITIC]` -> `CRITIC_VERDICT: AGREE` -> `Approved`) và khóa chống sửa `## Technical Plan` sau duyệt khớp `.agents/scripts/plan-approval.js:116-123,571-715`; `plan-approval.js status` trả JSON chính xác (`Exit 0`). |
| **S4 — Schema / Migration / Rules Budget** | `PASS` | `[SRC]`, `[CMD]` | Không đổi Room `AppDatabase` (v9). Tổng ký tự 4 file rule `always_on` (`00-core.md` `5463`, `02-quality.md` `5287`, `05-plan-review.md` `6464`, `06-docs.md` `2408` = `19622` ký tự) và giới hạn Antigravity (`24,000 bytes/file`, `20,000 tokens`, `[URL]` `https://antigravity.google`) được kiểm soát rõ. |
| **S5 — Concurrency / Path / Hook Boundary** | `PASS` | `[SRC]` | `fs.realpathSync.native` (`.agents/scripts/code-freeze-guard.js:185-192`) chống symlink escape; thứ tự `isInsideArtifactRoot` trước `isGeminiInternalPath` xử lý chính xác trường hợp đường dẫn artifact nằm dưới `.gemini/antigravity/brain/`. |
| **S6 — Regression & Cross-Feature Impact** | `PASS` | `[SRC]` | Đối soát đủ các tham chiếu chéo `AGENTS.md:3`, `.agents/agents/planner/agent.md:20`, `.agents/skills/apptruyen-investigate/SKILL.md:20,66`, `docs/lessons-learned.md:3`, `.agents/hooks.json:6,22` và `UNFROZEN_FILES` / `GRADLE_POST_APPROVAL_TASKS`. |
| **Domain — Android / Kotlin / AppTruyen Governance** | `PASS` | `[SRC]`, `[URL]` | Phù hợp môi trường Windows PowerShell 5.1, Node `node --test` (`https://nodejs.org/api/test.html`), Antigravity `PreToolUse`/`PostToolUse` (`https://antigravity.google`), giữ nguyên các bất biến Kotlin/Hilt/Room 3/Compose của AppTruyen. |

#### 4. Claim Verification

- **Artifact root vs `.gemini/`** (`Revision 3`, dòng `254-278`): Khẳng định `ARTIFACT_ROOT` nằm bên trong `.gemini/antigravity/brain/` khớp với `.agents/scripts/code-freeze-guard.js:23,822-840` và cấu trúc `artifactDirectoryPath` của Antigravity (`[URL]` `https://antigravity.google`).
- **Command tokenization với glob test** (`Revision 3`, dòng `314-320`): Khẳng định `node --test .agents/scripts/*.test.js` cần ký tự `*` trong token unquoted non-URL khớp với `.agents/scripts/code-freeze-guard.js:362` và tài liệu Node.js Test Runner (`[URL]` `https://nodejs.org/api/test.html`).
- **Quy trình lật trạng thái header sau Critic verdict** (`Revision 3`, dòng `283, 289-301`): Khẳng định cần kiểm tra `afterContent` ở tail sau marker `[AWAITING_CRITIC]` hoặc `### Audit Run` cuối cùng khớp với `.agents/scripts/plan-approval.js:48,116-123,571-715`.
- **Phân tầng Gradle tasks & `UNFROZEN_FILES`** (`Revision 3`, dòng `265, 305-306, 316`): Khẳng định giữ `GRADLE_POST_APPROVAL_TASKS` (`ktlintFormat`, `clean`, `installDebug`) phụ thuộc `isPlanApproved` và `assembleRelease`/`bundleRelease` luôn hỏi khớp với `.agents/scripts/code-freeze-guard.js:29,52,886` và `.agents/scripts/code-freeze-guard.test.js:411-415`.

#### 5. Adversarial Timelines

1. **Timeline S3 (Lật header 2 bước sau khi Critic đồng thuận)**:
   - `t0`: Plan đang ở `Ready for Review` (`plan-approval.js status` -> `approved: false`, `reason: "[STATUS_NOT_UNLOCKING]"`).
   - `t1`: Critic append kết luận `CRITIC_VERDICT: AGREE` vào phần `### Audit Run` cuối sau `[AWAITING_CRITIC]`, chưa đổi header -> `checkPlanWriteGuard` kiểm tra tail sau `[AWAITING_CRITIC]` hoặc `### Audit Run` cuối và cho phép ghi 1 chunk append-only.
   - `t2`: Orchestrator thực hiện bước 2 sửa đúng dòng header `> **Trạng thái**: Ready for Review` -> `Approved` (giữ `## Technical Plan` nguyên vẹn). Vì `afterContent` giữ nguyên tail đã có `CRITIC_VERDICT: AGREE`, `checkPlanWriteGuard` không chặn nhầm bước lật header.
   - `t3`: Nếu có tác nhân sửa `## Technical Plan` ở bước sau khi đã `Approved`, `detectApprovalTransition` / `plan-scope.js` chặn với `[APPROVED_PLAN_LOCKED]`.
2. **Timeline S5 (Đọc/ghi đồng thời giữa Artifact dir dưới `.gemini/` và internal `.gemini/` + lệnh chứa `*`)**:
   - `t0`: Tool gọi `write_to_file` hoặc `read_file` tới `<appDataDir>/brain/<conversation-id>/walkthrough.md`. `fs.realpathSync.native` chuẩn hóa path; `guard-paths.js` kiểm tra `isSecretPath` (không chứa `.gemini/**`), rồi `isInsideArtifactRoot` / `isAntigravityArtifact` trả `true` trước `isGeminiInternalPath` -> được phép ghi/đọc artifact hợp lệ.
   - `t1`: Tool đọc file nội bộ khác dưới `.gemini/` ngoài `ARTIFACT_ROOT` -> qua `isInsideArtifactRoot` (`false`), rơi vào `isGeminiInternalPath` (`true`) -> bị chặn/hỏi (`ask`).
   - `t2`: Tool chạy `node --test .agents/scripts/*.test.js` -> `tokenizeCommand` chấp nhận `*` trong token tham số lệnh test, còn nếu kẻ gọi truyền `*` vào `read_file` hay `git diff` hoặc URL `curl.exe` -> `isSafeReadPath` / `isSafeGitOperand` / `CURL_URL_RE` vẫn chặn ngay.

#### 6. Commands Executed

1. `node .agents/scripts/plan-approval.js status --plan docs/plans/2026-12-08-adopt-taktwake-governance-implementation-plan.md` — **Exit code: `0`** (`approved: false`, `status: "Ready for Review"`, `reason: "[STATUS_NOT_UNLOCKING]"`).
2. *(Baseline đã chạy trên cùng workspace ở lượt trước)*: `node --test` (`code-freeze-guard.test.js` `36`, `plan-approval.test.js` `13`, `review-run.test.js` `10` -> `59/59` pass, **Exit code: `0`**); `.\gradlew.bat compileDebugKotlin` (**Exit code: `0`**, `BUILD SUCCESSFUL in 27s`); kiểm tra độ dài 4 rule `always_on` (`19622` ký tự, **Exit code: `0`**).

#### 7. Các Tấn Công Đã Thử (Attempted Attack Vectors)

1. **Bypass `.gemini/` Secret Guard & Symlink Escape qua `ARTIFACT_ROOT`**: Thử kịch bản đường dẫn trỏ ra ngoài `ARTIFACT_ROOT` vào `.gemini/` nội bộ hoặc dùng symlink/junction trỏ vào `.git/`/`keystore`. Kiểm chứng `[SRC]` tại `.agents/scripts/code-freeze-guard.js:23,147-157,185-192,822-840` cùng thiết kế `guard-paths.js` (Revision 3 dòng `254-278`, `TC-01`/`TC-02` dòng `376-377`, `R6` dòng `436`): `fs.realpathSync.native` giải quyết realpath trước khi so sánh biên, `isInsideArtifactRoot` chỉ mở đúng vùng `ARTIFACT_ROOT` trước khi `isGeminiInternalPath` khóa phần `.gemini/` còn lại.
2. **Shell Injection / Read Wildcard Escape qua phép mở `*` trong `tokenizeCommand`**: Thử kịch bản chèn `|`, `;`, `&&`, `$()` hoặc truyền `*` vào đường dẫn đọc/git/curl sau khi `tokenizeCommand` cho phép `*`. Kiểm chứng `[SRC]` tại `.agents/scripts/code-freeze-guard.js:317-369,406-468` và `.agents/scripts/code-freeze-guard.test.js:411-415` cùng thiết kế `command-policy.js` (Revision 3 dòng `314-320`, `TC-09` dòng `384`): regex `/^[A-Za-z0-9_./\\:=+*-]+$/` chỉ mở `*` cho token unquoted non-URL trong command allowlist, còn ký tự metacharacter shell và wildcard tại `isSafeReadPath`, `isSafeGitOperand`, `CURL_URL_RE` vẫn bị chặn.
3. **Giả mạo `CRITIC_VERDICT: AGREE` hoặc lách khóa plan qua định dạng metadata**: Thử kịch bản chèn chuỗi `CRITIC_VERDICT: AGREE` ở phần trên file hoặc dùng metadata `- ` để lách `parsePlanHeader` / sửa lén `## Technical Plan` khi chuyển sang `Approved`. Kiểm chứng `[SRC]` tại `.agents/scripts/plan-approval.js:48,116-123,571-715` cùng thiết kế `plan-scope.js` (Revision 3 dòng `283, 289-301`, `TC-07` dòng `382`): `parsePlanHeader` chỉ đọc block metadata liền ngay sau H1 đầu tiên, còn `checkPlanWriteGuard` chỉ xét tail sau `[AWAITING_CRITIC]` hoặc `### Audit Run` cuối cùng trên `afterContent` và khóa mọi sửa đổi ngoài header đối với `## Technical Plan`.
4. **Lệch quyền chạy task Gradle nhạy cảm sau khi plan được duyệt (`assembleRelease`) hoặc `UNFROZEN_FILES` lỗi thời**: Thử kịch bản sau khi plan `Approved` vẫn tự chạy `assembleRelease` không hỏi User hoặc dựa vào `UNFROZEN_FILES` cũ ở root. Kiểm chứng `[SRC]` tại `.agents/scripts/code-freeze-guard.js:29,52,886` cùng thiết kế Revision 3 (dòng `42-43, 265, 305-306, 316`, `TC-02` dòng `377`, `TC-09` dòng `384`): `GRADLE_POST_APPROVAL_TASKS` giới hạn tại `ktlintFormat`, `clean`, `installDebug`, còn `assembleRelease`/`bundleRelease` luôn giữ mức `ask`; `UNFROZEN_FILES` ở root được loại bỏ rõ ràng để khớp `docs/**/*.md` và `05-plan-review.md`.

**Kết luận**: APPROVED · BLOCKER 0 · MAJOR 0

[PLAN_APPROVED]
