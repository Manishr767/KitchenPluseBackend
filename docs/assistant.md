# KitchenPulse Assistant — read-only intelligence

The logged-in workspace exposes `GET /api/assistant/capabilities` and `POST /api/assistant/ask`. Every question is authenticated using the existing JWT filter. There are no write tools, generative SQL, arbitrary commands, user passwords, or direct model access to the database. The read module uses a fixed list of parameterized SELECT queries, a read-only transaction and a 50-row response cap. The restricted role is enforced before data lookup. All answers state scope and source; each request is independent and there is no server-side chat log.

## Supported reads

- Latest submitted inventory by branch and ingredient (not live consumption or a guaranteed balance).
- Submitted stock-count history for the past 1–90 days (30 by default), including count IDs and UTC time.
- Difference between the two most recent submitted counts for each branch/ingredient; an omitted ingredient is not a zero.
- Out-of-stock recorded quantities (zero), or user-defined quantity thresholds with a comparable unit. No reorder thresholds are assumed.
- Shared ingredient catalog, pending approval queue and request statuses.
- Warehouse dispatch history for ADMIN and WAREHOUSE_MANAGER only. A recorded dispatch is not proof of delivery. Driver tracking is not implemented in the underlying project.

Delivery personnel can ask about the shared catalog only. Branch staff must have an assigned branch and cannot read another branch. Admin, office and warehouse inventory visibility mirrors existing endpoints. Request and dispatch visibility follows the existing controller role matrix. Records of users, passwords, review notes and secrets are excluded.

## Local mode and optional Gemini intent classification

Local mode works without paid services or keys, interpreting supported natural-language keywords and names, and returning reports grounded in actual Postgres data. It is deliberately not an LLM, and unsupported questions return help rather than inventing answers.

An optional Google Gemini intent classifier can broaden natural-language interpretation. It receives only user-entered question text and an enum of allowed read-operation names; it does not receive restaurant database records, account details, JWTs, database credentials or API write tools. Questions themselves may contain sensitive information. Enable externally only after the owner approves that data flow and verifies the provider's account, retention and billing terms. Use Render secret environment variables, never a frontend variable or a committed key:

- `ASSISTANT_GEMINI_ENABLED=true`
- `GEMINI_API_KEY` (secret)
- `ASSISTANT_GEMINI_MODEL` (a currently available model ID without the `models/` prefix; choose from the owner's Gemini account)

Known supported local intents do not call Gemini. An unknown question may call it to select a single validated enum, with a timeout and a per-user rate limit. On errors or unsupported responses the app returns local help. The backend validates roles and selectors and composes the final answer from authorized database records; the model cannot supply result data or select a user/branch. Model configuration is disabled by default and must not be tested with production data without explicit consent. See [Google's Gemini API quickstart](https://ai.google.dev/gemini-api/docs/quickstart). No new schema migration is required.

## Examples

`{"question":"Show stock below 5 kg","branchId":1}`

`{"question":"Compare the two latest stock counts","ingredientId":7}`

`{"question":"Show stock history for the last 14 days","branchId":1,"ingredientId":7}`

`{"question":"Show pending approvals"}`

Use optional filters if an ingredient or branch name is ambiguous. Answers are capped at 50 matching rows; narrow filters to see more. Branch scope is never derived from model output.

## Verification

Run normal Maven tests (Docker/Testcontainers required for integration). `AssistantApiTest` exercises role boundaries, known quantities, history, comparisons, thresholds and refusal to change stock. The additional opt-in `scripts/assistant-smoke.py` expects a disposable local backend running at `127.0.0.1:18085` with test-only bootstrap admin, and requires `KITCHENPULSE_ASSISTANT_TEST_ONLY=yes`; it creates test fixtures in that isolated DB. Never run it against production.
