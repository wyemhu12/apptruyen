import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import {
  checkPlanWriteGuard,
  containsPreApprovedMarkers,
  getLatestPlanState,
  isClosed,
  isUnlocking,
  parsePlanHeader,
  parseTechnicalPlanFiles,
} from "./plan-scope.js";

function makeTempRepo() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apptruyen-ps-"));
  fs.mkdirSync(path.join(dir, "docs", "plans"), { recursive: true });
  return dir;
}

const APPROVED_BULLET_PLAN = `# Plan: Feature A

- **Status**: Approved
- **Revision**: 1

## Technical Plan

- \`[MODIFY]\` \`app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt\`
- \`[NEW]\` \`app/src/main/java/com/personal/apptruyen/ui/home/HomeBanner.kt\`

## Audit History

### Audit Run 1
**Verdict**: APPROVED

[PLAN_APPROVED]
`;

const LEGACY_COMPLETED_PLAN = `# Kế hoạch triển khai: Legacy

> **Trạng thái**: Completed
> **Revision**: 1

## Technical Plan

- \`[MODIFY]\` \`app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt\`

## Audit History

[PLAN_APPROVED]
`;

const LEGACY_SUPERSEDED_PLAN = `# Kế hoạch triển khai: Old

> **Trạng thái**: Superseded
> **Revision**: 1

## Technical Plan
`;

test("TC-05: parsePlanHeader supports bullet & blockquote, enforces dual condition, and parses only strict single-path bullets", () => {
  assert.equal(parsePlanHeader(APPROVED_BULLET_PLAN).status, "Approved");
  assert.equal(isUnlocking(APPROVED_BULLET_PLAN), true);
  assert.equal(parsePlanHeader(LEGACY_COMPLETED_PLAN).status, "Completed");
  assert.equal(isClosed(LEGACY_COMPLETED_PLAN), true);
  assert.equal(isClosed(LEGACY_SUPERSEDED_PLAN), true);

  // In Progress must NOT unlock
  const inProgressPlan = APPROVED_BULLET_PLAN.replace("- **Status**: Approved", "- **Status**: In Progress");
  assert.equal(isUnlocking(inProgressPlan), false);

  // Missing [PLAN_APPROVED] as last non-blank line must NOT unlock
  const missingTag = APPROVED_BULLET_PLAN.replace("[PLAN_APPROVED]", "extra line");
  assert.equal(isUnlocking(missingTag), false);

  // parseTechnicalPlanFiles ignores fenced code blocks, tables, and rejects braces/globs/ranges
  const noisy = `# Plan

- **Status**: Approved

## Technical Plan

\`\`\`markdown
- \`[MODIFY]\` \`app/src/main/java/FakeInsideCodeBlock.kt\`
\`\`\`

| Action | File |
| --- | --- |
| \`[MODIFY]\` | \`app/src/main/java/TableEntry.kt\` |

- \`[MODIFY]\` \`app/src/main/java/ValidFile.kt\`
- \`[MODIFY]\` \`.agents/rules/{00,01}.md\`
- \`[MODIFY]\` \`.agents/scripts/*.js\`

## Verification Plan
- \`[MODIFY]\` \`app/src/main/java/OutsideSection.kt\`
`;
  assert.deepEqual(parseTechnicalPlanFiles(noisy), ["app/src/main/java/ValidFile.kt"]);
});

test("TC-05: APPROVED_PLAN_LOCKED blocks editing body of Approved plan but allows 1-chunk status header close", () => {
  const injectFile = checkPlanWriteGuard({
    toolName: "edit_file",
    targetText: "- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeBanner.kt`",
    replacementText:
      "- `[NEW]` `app/src/main/java/com/personal/apptruyen/ui/home/HomeBanner.kt`\n- `[MODIFY]` `app/src/main/java/com/personal/apptruyen/data/repository/StoryRepository.kt`",
    diskContent: APPROVED_BULLET_PLAN,
  });
  assert.equal(injectFile.decision, "ask");
  assert.equal(injectFile.code, "APPROVED_PLAN_LOCKED");

  const closeHeader = checkPlanWriteGuard({
    toolName: "edit_file",
    targetText: "- **Status**: Approved",
    replacementText: "- **Status**: Completed",
    diskContent: APPROVED_BULLET_PLAN,
  });
  assert.equal(closeHeader.decision, "allow");

  // Single-chunk edit with surrounding context lines (changing ONLY the status line) -> allow
  const closeHeaderWithContext = checkPlanWriteGuard({
    toolName: "edit_file",
    targetText: "- **Status**: Approved\n- **Revision**: 1",
    replacementText: "- **Status**: Completed\n- **Revision**: 1",
    diskContent: APPROVED_BULLET_PLAN,
  });
  assert.equal(closeHeaderWithContext.decision, "allow");

  // Single-chunk edit that ALSO changes Revision alongside Status -> blocked by APPROVED_PLAN_LOCKED
  const sneakEditWithClose = checkPlanWriteGuard({
    toolName: "edit_file",
    targetText: "- **Status**: Approved\n- **Revision**: 1",
    replacementText: "- **Status**: Completed\n- **Revision**: 2",
    diskContent: APPROVED_BULLET_PLAN,
  });
  assert.equal(sneakEditWithClose.decision, "ask");
  assert.equal(sneakEditWithClose.code, "APPROVED_PLAN_LOCKED");
});

test("TC-06: getLatestPlanState handles 24+ legacy closed plans, global scan for old blocking plan, PLAN_REOPEN & CLOSE_BLOCKING_PLAN", () => {
  const repo = makeTempRepo();
  try {
    for (let i = 1; i <= 23; i += 1) {
      const day = String(i).padStart(2, "0");
      fs.writeFileSync(path.join(repo, "docs", "plans", `2026-10-${day}-legacy-plan.md`), LEGACY_COMPLETED_PLAN, "utf8");
    }
    fs.writeFileSync(path.join(repo, "docs", "plans", "2026-10-24-old-plan.md"), LEGACY_SUPERSEDED_PLAN, "utf8");

    const allClosed = getLatestPlanState(repo);
    assert.equal(allClosed.status, "frozen");
    assert.equal(allClosed.blockingPlans.length, 0);

    // Adding an Approved plan unlocks its declared files
    fs.writeFileSync(path.join(repo, "docs", "plans", "2026-12-08-feature-a.md"), APPROVED_BULLET_PLAN, "utf8");
    const unlocked = getLatestPlanState(repo);
    assert.equal(unlocked.status, "approved");
    assert.equal(unlocked.allowedFiles.has("app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt"), true);

    // An older Draft plan MUST freeze the entire repo even if a newer plan is Approved
    const oldDraft = `# Plan: Old Draft\n\n- **Status**: Draft\n\n## Technical Plan\n`;
    fs.writeFileSync(path.join(repo, "docs", "plans", "2026-11-01-old-draft.md"), oldDraft, "utf8");
    const blocked = getLatestPlanState(repo);
    assert.equal(blocked.status, "frozen");
    assert.equal(blocked.blockingPlans.length, 1);

    // Reopening a Completed plan -> PLAN_REOPEN
    const reopen = checkPlanWriteGuard({
      toolName: "edit_file",
      targetText: "> **Trạng thái**: Completed",
      replacementText: "> **Trạng thái**: Ready for Review",
      diskContent: LEGACY_COMPLETED_PLAN,
    });
    assert.equal(reopen.decision, "ask");
    assert.equal(reopen.code, "PLAN_REOPEN");

    // Self-closing a Ready for Review plan -> CLOSE_BLOCKING_PLAN
    const readyPlan = `# Plan\n\n- **Status**: Ready for Review\n\n## Technical Plan\n`;
    const selfClose = checkPlanWriteGuard({
      toolName: "edit_file",
      targetText: "- **Status**: Ready for Review",
      replacementText: "- **Status**: Completed",
      diskContent: readyPlan,
    });
    assert.equal(selfClose.decision, "ask");
    assert.equal(selfClose.code, "CLOSE_BLOCKING_PLAN");
  } finally {
    fs.rmSync(repo, { recursive: true, force: true });
  }
});

test("TC-07: blocks In Progress/Approved 1-step unlock and enforces Critic Pass (both 1-step and 2-step flows)", () => {
  assert.equal(containsPreApprovedMarkers("> **Trạng thái**: In Progress"), true);
  assert.equal(containsPreApprovedMarkers("- **Status**: Approved"), true);
  assert.equal(containsPreApprovedMarkers("[PLAN_APPROVED]"), true);

  const normalReady = `# Plan: UI Tweaks

- **Status**: Ready for Review

## Technical Plan
- \`[MODIFY]\` \`app/src/main/java/com/personal/apptruyen/ui/home/HomeScreen.kt\`

## Audit History
`;
  const jumpInProgress = checkPlanWriteGuard({
    toolName: "edit_file",
    targetText: "- **Status**: Ready for Review",
    replacementText: "- **Status**: In Progress",
    diskContent: normalReady,
  });
  assert.equal(jumpInProgress.decision, "ask");
  assert.equal(jumpInProgress.code, "PRE_APPROVED_GUARD");

  // High-risk plan touching AppDatabase.kt skipping Critic Pass -> CRITIC_PASS_REQUIRED
  const highRiskReady = `# Plan: DB Upgrade

- **Status**: Ready for Review

## Technical Plan
- \`[MODIFY]\` \`app/src/main/java/com/personal/apptruyen/data/local/AppDatabase.kt\`

## Audit History
`;
  const skipCritic = checkPlanWriteGuard({
    toolName: "edit_file",
    targetText: "- **Status**: Ready for Review",
    replacementText: "- **Status**: Approved",
    diskContent: highRiskReady,
  });
  assert.equal(skipCritic.decision, "ask");
  assert.equal(skipCritic.code, "CRITIC_PASS_REQUIRED");

  // Awaiting Critic without CRITIC_VERDICT: AGREE after [AWAITING_CRITIC] -> CRITIC_VERDICT_MISSING
  const awaitingWithoutAgree = `# Plan: DB Upgrade

- **Status**: Awaiting Critic

## Technical Plan
- \`[MODIFY]\` \`app/src/main/java/com/personal/apptruyen/data/local/AppDatabase.kt\`
Note: CRITIC_VERDICT: AGREE spoofed above marker!

## Audit History

### Audit Run 1
[AWAITING_CRITIC]
`;
  const missingVerdict = checkPlanWriteGuard({
    toolName: "edit_file",
    targetText: "- **Status**: Awaiting Critic",
    replacementText: "- **Status**: Approved",
    diskContent: awaitingWithoutAgree,
  });
  assert.equal(missingVerdict.decision, "ask");
  assert.equal(missingVerdict.code, "CRITIC_VERDICT_MISSING");

  // Valid 2-step Critic Pass flow:
  // Step 1: Critic appends Audit Run 2 with CRITIC_VERDICT: AGREE (status remains Awaiting Critic) -> allow
  const criticAppend = checkPlanWriteGuard({
    toolName: "edit_file",
    targetText: "### Audit Run 1\n[AWAITING_CRITIC]",
    replacementText: "### Audit Run 1\n[AWAITING_CRITIC]\n\n### Audit Run 2 (Critic)\nCRITIC_VERDICT: AGREE",
    diskContent: awaitingWithoutAgree,
  });
  assert.equal(criticAppend.decision, "allow");

  // Step 2: 1-chunk header flip Awaiting Critic -> Approved -> ask with PRE_APPROVED_GUARD (NOT CRITIC_VERDICT_MISSING!)
  const afterStep1 = awaitingWithoutAgree.replace(
    "### Audit Run 1\n[AWAITING_CRITIC]",
    "### Audit Run 1\n[AWAITING_CRITIC]\n\n### Audit Run 2 (Critic)\nCRITIC_VERDICT: AGREE",
  );
  const step2HeaderFlip = checkPlanWriteGuard({
    toolName: "edit_file",
    targetText: "- **Status**: Awaiting Critic",
    replacementText: "- **Status**: Approved",
    diskContent: afterStep1,
  });
  assert.equal(step2HeaderFlip.decision, "ask");
  assert.equal(step2HeaderFlip.code, "PRE_APPROVED_GUARD");
  assert.doesNotMatch(step2HeaderFlip.reason, /CRITIC_VERDICT_MISSING/);
});
