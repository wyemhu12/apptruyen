# AppTruyen Agent Governance (Gemini-Native MAS)

All subagents run with `model: inherit` (no external Dual CLI). Quality is enforced through independent evidence-backed audits (`Critic Floor >= 3`), deterministic `verify-plan.mjs` / `verify-docs.mjs` checks, an Independent Critic Pass on high-risk plans, and a `PreToolUse` Code Freeze Guard.

## Workflow Diagram
```text
User Request ─▶ @planner (docs/plans/*.md, 10 H2 sections)
                    │
                    ▼
           node scripts/verify-plan.mjs
                    │
                    ▼
              @reviewer (Critic Floor >= 3, [SRC]/[CMD])
                    │
         ┌──────────┴──────────┐
   CRITIC_REQUIRED no    CRITIC_REQUIRED yes
         │                     │
         ▼                     ▼
  [PLAN_APPROVED]       [AWAITING_CRITIC] ─▶ Fresh @reviewer (Critic Mode)
         │                                         │
         └───────────────────┬─────────────────────┘
                             ▼
                  Implementation + Tier 2 Verify
                             │
                             ▼
                Status: Completed (Repo Re-Frozen)
                             │
                             ▼ (on-demand)
                            @qa
```

## Directory Catalog
- [rules/00-core.md](rules/00-core.md) … [rules/06-docs.md](rules/06-docs.md)
- [agents/planner/agent.md](agents/planner/agent.md)
- [agents/reviewer/agent.md](agents/reviewer/agent.md)
- [agents/qa/agent.md](agents/qa/agent.md)
- [skills/README.md](skills/README.md)
- [hooks.json](hooks.json)
