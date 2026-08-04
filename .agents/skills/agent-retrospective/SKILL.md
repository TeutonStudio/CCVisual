---
name: agent-retrospective
description: Improve CCVisual agent instructions after completed work using verified lessons, without mixing those changes into feature commits.
---

# Agent Retrospective

After a substantial task, inspect:

- which repository fact was difficult to discover;
- which instruction was ambiguous;
- which missing test allowed avoidable risk;
- which repeated command deserves a script;
- which document is stale;
- whether a finding is version-specific.

Only persist a lesson when it is reproduced or otherwise verified. Add the applicable platform versions and a validating test or source. Do not turn a single unexplained failure into a permanent project rule.

Agent, documentation and workflow improvements receive a separate commit from gameplay work.
