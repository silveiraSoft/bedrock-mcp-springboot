# bedrock-mcp-springboot

> 🇪🇸 [Versión en español](README.es.md)

**Talk to your REST API in natural language.** This project puts a natural-language gateway **and** a
[Model Context Protocol (MCP)](https://modelcontextprotocol.io) server in front of a Spring Boot REST API. The AI is
**Amazon Bedrock** (Claude, Converse API with tool use), protected by **Amazon Bedrock Guardrails**.

`Java 25 · Spring Boot 4.1.2 · Spring AI 2.0.2 · AWS SDK 2.55.14 · springdoc-openapi 3 · Maven · Docker · Floci · Valkey`

| 📘 API docs | Where |
|---|---|
| Swagger UI (public page) | <https://silveirasoft.github.io/bedrock-mcp-springboot/api/> ¹ |
| Open the contract in Swagger Editor | [editor.swagger.io ↗](https://editor.swagger.io/?url=https://raw.githubusercontent.com/silveiraSoft/bedrock-mcp-springboot/main/docs/api/openapi.yaml) |
| Live docs from the code (running app) | `http://localhost:8080/swagger-ui.html` · JSON `http://localhost:8080/v3/api-docs` |
| Contract file | [`docs/api/openapi.yaml`](docs/api/openapi.yaml) |

¹ Available once GitHub Pages is enabled for the `docs/` folder (see [API documentation](#5-api-documentation-swagger--openapi)).

> **Project status — v0.1.0 prototype.** The code, architecture and decisions are complete, but the build and the
> end-to-end flow have **not been verified yet** (first green build pending), and nothing is deployed. Treat it as a
> reference implementation until the tests pass in CI.

## 🚀 Start here — guides

| I want to… | Guide |
|---|---|
| **Run it locally, publish it with Cloudflare and let someone use the MCP from Claude, another AI client or their own app** — including what each client must configure and what data it needs | **[MCP getting started & connection guide](docs/guides/mcp-connection-guide.md)** |
| A quick demo for one other person from my PC (step by step, with costs and safety) | [Local demo: Floci + Cloudflare Tunnel](docs/guides/local-demo.md) ([ES](docs/guides/local-demo.es.md)) |
| Run it on AWS (free-plan low-cost path, or AgentCore Gateway on a paid plan) | [AWS deployment](docs/guides/aws-deployment.md) ([ES](docs/guides/aws-deployment.es.md)) |
| See the API | [Swagger / OpenAPI](#5-api-documentation-swagger--openapi) |
| Understand the design decisions | [Why this architecture](#9-why-this-architecture) · [ADRs](docs/adr) |

---

## Contents
1. [What it is and why](#1-what-it-is-and-why)
2. [How it works](#2-how-it-works)
3. [What you get](#3-what-you-get)
4. [Install and run](#4-install-and-run)
5. [API documentation (Swagger / OpenAPI)](#5-api-documentation-swagger--openapi)
6. [Use the MCP server](#6-use-the-mcp-server)
7. [Let other people, Claude accounts and apps use it](#7-let-other-people-claude-accounts-and-apps-use-it)
8. [Deploy it](#8-deploy-it)
9. [Why this architecture](#9-why-this-architecture) — incl. [why Bedrock](#91-why-amazon-bedrock) and [Floci vs a real AWS account](#92-why-floci-and-when-to-use-a-real-aws-account)
10. [When to use it (and when not)](#10-when-to-use-it-and-when-not)
11. [Comparison with other languages and MCP approaches](#11-comparison-with-other-languages-and-mcp-approaches)
12. [Configuration, profiles and AWS identity](#12-configuration-profiles-and-aws-identity)
13. [Tests, project structure, security](#13-tests-project-structure-security)

---

## 1. What it is and why

Most companies already have REST APIs. Users and AI agents increasingly want to use them by **asking**, not by
filling forms or reading API references: *"Do you have a 2-person tent under $400? Is it in stock?"*

This project shows a production-minded way to do that **without rewriting the API**:

- **For your own frontends (web, mobile, partners):** `POST /api/v1/chat` receives a sentence, the model decides which
  API operations to call (tools), the service calls them and answers in Spanish or English. Your frontend needs no AI
  knowledge.
- **For AI agents and assistants (Claude, ChatGPT, IDEs, other agents):** `POST /mcp` publishes the same operations as
  MCP tools. The client brings its own model and calls your API through the standard protocol.
- **Safety first:** every prompt and answer of the chat goes through Bedrock Guardrails (prompt injection, PII masking,
  denied topics), tools are narrow and validated, and in QA/PROD every call needs a JWT.

The catalog API in this repo (products and orders) is a **sample**. Replace it with your own API: the pattern stays.

## 2. How it works

```mermaid
flowchart LR
  U["User / frontend<br/>'tents under $400?'"] -->|POST /api/v1/chat| C
  A["AI client<br/>(Claude, ChatGPT, IDE)"] -->|POST /mcp · tools/call| M
  subgraph APP["Spring Boot service (one deployable)"]
    C["Chat service"] --> G1["Guardrail INPUT"] --> L["Claude on Bedrock<br/>(Converse + tool use)"]
    L -->|tool call| T["Tools<br/>search_products · get_product · create_order"]
    M["MCP server<br/>(Streamable HTTP, stateless)"] --> T
    T --> R["REST API<br/>/api/v1/products · /orders"]
    L --> G2["Guardrail OUTPUT"] --> C
  end
  T -. cache .-> V[("Valkey")]
```

1. **Chat path:** guardrail on the input → the model chooses tools → each tool calls the REST API (with the user's
   token) → guardrail on the output → stable JSON answer (`answer`, `guardrail`, `usage`, `conversationId`).
2. **MCP path:** the external AI client does the reasoning; the service only exposes the tools. No Bedrock cost on
   this path.

Full target architecture (API Gateway, WAF, Cognito, ECS Fargate, AgentCore Gateway, VPC endpoints) with diagrams:
[`docs/architecture/architecture.md`](docs/architecture/architecture.md) ·
[draw.io](docs/architecture/architecture.drawio).

![AWS architecture](docs/architecture/architecture-aws.png)

## 3. What you get

| Endpoint | Purpose |
|---|---|
| `POST /api/v1/chat` | Natural language → Guardrail (input) → Claude on Bedrock → tools → REST API → Guardrail (output) |
| `POST /mcp` | MCP server (Streamable HTTP, stateless) with the tools `search_products`, `get_product`, `create_order` |
| `GET /api/v1/products`, `GET /api/v1/products/{id}`, `POST /api/v1/orders` | Sample business REST API (replace with yours) |
| `GET /swagger-ui.html`, `GET /v3/api-docs` | Swagger UI and OpenAPI generated from the code (disabled in PROD) |
| `GET /actuator/health/{liveness,readiness}` | Health probes for ECS/ALB |

> ⚠️ `create_order` has a side effect. Release 1 is planned as **read-only**: set `CREATE_ORDER_ENABLED=false`
> (property `app.tools.create-order-enabled`) before exposing the MCP endpoint to anyone else — the tool then refuses
> to create orders.

## 4. Install and run

### 4.1 Prerequisites
| Tool | Why | Check |
|---|---|---|
| **JDK 25** (Temurin, Corretto…) | build and run | `java -version` |
| **Docker Desktop** (Compose v2) | Floci (AWS emulator) and Valkey (cache) | `docker compose version` |
| **Git** (Windows: Git for Windows) | clone | `git --version` |
| *Optional* **AWS CLI v2** + IAM Identity Center access to an account with Bedrock model access | real AI and guardrails | `aws --version` |
| *Optional* **Node.js 18+** | MCP Inspector (`npx`) | `node -v` |

Maven is **not** required: the project ships the Maven Wrapper (`./mvnw`, Windows `mvnw.cmd`).

### 4.2 Quick start (5 minutes, no AWS account)
> 👉 Want another person to try it from **their Claude account** while it runs on your PC? Follow the step-by-step
> **[local demo guide with Floci + Cloudflare Tunnel](docs/guides/local-demo.md)** ([español](docs/guides/local-demo.es.md)).

```bash
git clone https://github.com/silveiraSoft/bedrock-mcp-springboot.git
cd bedrock-mcp-springboot

docker compose --profile offline up -d           # Floci :4566, Valkey :6379, Ollama :11434
docker exec ollama ollama pull qwen3:8b          # local model with tool calling (~5 GB download)

# Linux/macOS
SPRING_PROFILES_ACTIVE=local,local-offline ./mvnw spring-boot:run
# Windows (cmd)
set SPRING_PROFILES_ACTIVE=local,local-offline && mvnw.cmd spring-boot:run
# Windows (PowerShell)
$env:SPRING_PROFILES_ACTIVE="local,local-offline"; .\mvnw.cmd spring-boot:run
```
Then:
```bash
curl http://localhost:8080/actuator/health
curl "http://localhost:8080/api/v1/products?category=camping"
curl -X POST http://localhost:8080/api/v1/chat -H "Content-Type: application/json" \
     -d '{"message":"Do you have a 2-person tent under 400 dollars?"}'
```
Open **<http://localhost:8080/swagger-ui.html>** to explore and try the API, and
[`docs/api/requests.http`](docs/api/requests.http) (IntelliJ HTTP Client / VS Code REST Client) for ready-made calls,
including guardrail tests and MCP calls.

### 4.3 Option A — real Bedrock (recommended for real results)
```bash
docker compose up -d                              # Floci :4566 (+ seeds the app secret) and Valkey :6379
aws configure sso --profile bedrock-dev           # once — IAM Identity Center, no access keys
aws sso login --profile bedrock-dev
AWS_PROFILE=bedrock-dev ./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```
IntelliJ: *File → Open → pom.xml (as project)*, run `BedrockMcpApplication` with active profile `local` and
environment `AWS_PROFILE=bedrock-dev` (optional `GUARDRAIL_MODE=BEDROCK;GUARDRAIL_ID=<id>`).
Runbooks: [AWS SSO setup](docs/runbooks/aws-sso-setup.md) · [Guardrail setup](docs/runbooks/guardrail-setup.md).

### 4.4 Option B — everything in containers
```bash
cp .env.example .env                              # set AWS_PROFILE (and AWS_DIR on Windows)
./scripts/docker-build.sh                         # -> image bedrock-mcp-springboot:0.1.0 (PowerShell: .\scripts\docker-build.ps1)
docker compose --profile app up -d                # container name: bedrock-mcp-springboot
```

### 4.5 Option C — Floci Bedrock stub (CI wiring tests)
`SPRING_PROFILES_ACTIVE=local,floci-bedrock` — Bedrock calls go to Floci (fixed answer, no tool use). Set
`FLOCI_BEDROCK_BACKEND=proxy` to forward Converse to Ollama's OpenAI-compatible API.

### 4.6 Troubleshooting
| Symptom | Fix |
|---|---|
| `UnsupportedClassVersionError` / build fails on Java version | Use JDK 25 (`JAVA_HOME`) |
| Connection refused to `localhost:6379` or `:4566` | `docker compose up -d` and wait for healthy containers |
| Chat answers with an AWS error (502) | `aws sso login --profile bedrock-dev`; check model access in the Bedrock console and the region |
| Chat is slow offline | Ollama on CPU is slow; use a smaller model (`OLLAMA_MODEL`) or Option A |
| Windows: `dubious ownership` from Git | `git config --global --add safe.directory <path>` |

## 5. API documentation (Swagger / OpenAPI)

There are **two complementary sources**:

| Source | What | Best for |
|---|---|---|
| **Generated from the code** (springdoc) | `GET /v3/api-docs` (JSON), `/v3/api-docs.yaml`, Swagger UI at `/swagger-ui.html` | Always matches the running code; *Try it out* against your instance |
| **Contract file** [`docs/api/openapi.yaml`](docs/api/openapi.yaml) | Hand-maintained OpenAPI 3 contract, including the **MCP endpoint** (JSON-RPC, not a REST controller) and examples | API Gateway import, AgentCore Gateway OpenAPI target, reading without running anything |

Ways to view it:
1. **Running app:** <http://localhost:8080/swagger-ui.html>. Enabled in `local` and `qa`, disabled in `prod`
   (`springdoc.*.enabled=false`).
2. **Swagger Editor, no setup:**
   [open the contract ↗](https://editor.swagger.io/?url=https://raw.githubusercontent.com/silveiraSoft/bedrock-mcp-springboot/main/docs/api/openapi.yaml).
3. **Public page (GitHub Pages):** [`docs/api/index.html`](docs/api/index.html) renders the contract with Swagger UI.
   Enable it once: GitHub → *Settings → Pages → Build and deployment → Deploy from a branch → `main` / `/docs`*.
   The page is then at <https://silveirasoft.github.io/bedrock-mcp-springboot/api/>.

Keep both in sync: when a controller changes, export the generated YAML (`curl http://localhost:8080/v3/api-docs.yaml`)
and reconcile it with `docs/api/openapi.yaml` in the same pull request.

## 6. Use the MCP server

> Full walkthrough for new users and applications: **[MCP getting started & connection guide](docs/guides/mcp-connection-guide.md)**.

The MCP endpoint is `POST /mcp` (Streamable HTTP, **stateless**: every request stands alone, so any instance behind a
load balancer can answer). Tools: `search_products`, `get_product`, `create_order`.

### 6.1 See the raw tool results — MCP Inspector
```bash
npx @modelcontextprotocol/inspector
```
Transport **Streamable HTTP**, URL `http://localhost:8080/mcp` → *Connect* → *Tools* → `search_products` → *Run*. You
see exactly the JSON the API returns to the AI client.

### 6.2 With curl (JSON-RPC)
```bash
curl -s http://localhost:8080/mcp -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" -H "MCP-Protocol-Version: 2025-06-18" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'

curl -s http://localhost:8080/mcp -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" -H "MCP-Protocol-Version: 2025-06-18" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"search_products","arguments":{"query":"tent"}}}'
```

### 6.3 In natural language from Claude Code (same machine)
```bash
claude mcp add --transport http bedrock-mcp http://localhost:8080/mcp
claude    # then ask: "Which camping products are in stock and how much do they cost?"
```
Claude reads the tool descriptions, calls `search_products`, gets the JSON and answers in plain language.

## 7. Let other people, Claude accounts and apps use it

An MCP server is shared by **URL**, not by copying files. Whoever connects needs: (1) an **HTTPS URL reachable from
their client**, and (2) **credentials** if the server requires them.

| Who wants to use it | How | Needs |
|---|---|---|
| You, on your machine (Claude Code, Inspector, IDE) | `http://localhost:8080/mcp` | App running locally |
| **Another person's Claude account** (claude.ai web, Desktop, mobile) — step by step: [local demo guide](docs/guides/local-demo.md) | They add a **custom connector** with your MCP URL (Claude → Settings/Customize → Connectors → *Add custom connector*) | **Public HTTPS URL** — Claude connects from Anthropic's servers, so `localhost` does not work — and an auth mode Claude supports (below) |
| A Claude Team/Enterprise organization | An owner adds the connector once for the org | Same as above |
| ChatGPT (developer mode), Cursor, VS Code, Gemini CLI, other MCP clients | Add the same URL in their MCP settings | URL reachable from that client + auth |
| **Another application** that wants to query the API in natural language | Call `POST /api/v1/chat` (simplest) or use an MCP client SDK against `/mcp` | Network access + JWT (QA/PROD) |

### 7.1 Authentication for Claude connectors
Claude custom connectors support **no auth (authless)** and **OAuth 2.0 with Dynamic Client Registration or Client ID
Metadata Documents** (PKCE S256, `401` + `WWW-Authenticate` with protected-resource metadata). They do **not** use
machine-to-machine `client_credentials`: each user signs in. OAuth callback for hosted Claude apps:
`https://claude.ai/api/mcp/auth_callback`. See
[Claude connector authentication](https://claude.com/docs/connectors/building/authentication).

What this means for this project:
- **Demo / read-only public data:** authless is acceptable **only** with the write tool removed and for a limited time.
- **Real use:** the app is ready for both options, selected by configuration
  ([AWS deployment guide](docs/guides/aws-deployment.md)):
  - **Directly** (works on the AWS free plan): profile `aws` validates JWTs, `MCP_REQUIRED_SCOPE` restricts `/mcp` to a
    scope, and `MCP_RESOURCE_URL` + `MCP_AUTHORIZATION_SERVERS` publish RFC 9728 metadata and the
    `WWW-Authenticate … resource_metadata` hint so MCP clients can discover your authorization server (which must
    support DCR or CIMD for Claude.ai connectors).
  - **Behind Amazon Bedrock AgentCore Gateway** (paid plan, ADR-0009): the gateway authenticates clients and calls
    `/mcp` with an OAuth client-credentials token carrying `MCP_REQUIRED_SCOPE`.

### 7.2 Another application using natural language (no AI code in the client)
```bash
curl -X POST https://<your-api>/api/v1/chat \
  -H "Authorization: Bearer <JWT>" -H "Content-Type: application/json" \
  -d '{"message":"¿Tienen botas impermeables en stock?"}'
# → {"conversationId":"…","answer":"…","guardrail":{"input":"NONE","output":"NONE","reasons":[]},"usage":{…}}
```
```java
// Java (Spring RestClient)
record Chat(String conversationId, String message) {}
var answer = RestClient.create("https://<your-api>")
        .post().uri("/api/v1/chat")
        .header("Authorization", "Bearer " + jwt)
        .body(new Chat(null, "Which jackets are in stock?"))
        .retrieve().body(Map.class);
```
```javascript
// JavaScript / TypeScript
const res = await fetch("https://<your-api>/api/v1/chat", {
  method: "POST",
  headers: { "Content-Type": "application/json", Authorization: `Bearer ${jwt}` },
  body: JSON.stringify({ message: "Which jackets are in stock?" })
});
const { answer, conversationId } = await res.json();   // send conversationId back to continue
```
Choose **`/api/v1/chat`** when the client has no LLM (you pay Bedrock, guardrails are applied server-side). Choose
**`/mcp`** when the client is an AI agent with its own model (it pays its model; you only serve tools).

## 8. Deploy it

| Option | Effort | Use it for | Notes |
|---|---|---|---|
| **A. Temporary tunnel** — [guide](docs/guides/local-demo.md) | minutes | Demo to another person or Claude account | `cloudflared tunnel --url http://localhost:8080` gives a free public HTTPS URL (no Cloudflare account needed); connector URL = `https://<tunnel>/mcp`. Your PC must stay on. Authless ⇒ `CREATE_ORDER_ENABLED=false`, share the URL privately, stop the tunnel afterwards |
| **B. AWS target architecture** (recommended) | days | QA/PROD, real users and agents | ECS Fargate ARM64 + internal ALB + API Gateway (WAF, Cognito) for `/api/v1/*`; AgentCore Gateway (or an OAuth front door) for `/mcp`; Valkey; Secrets Manager; VPC endpoints. See [architecture](docs/architecture/architecture.md) and ADR-0002/0003/0009 |
| **C. Low-cost AWS (free plan)** — [guide](docs/guides/aws-deployment.md) | hours | Tests and demos on AWS | Profile **`aws`**: one ECS Fargate task + Cognito + Bedrock, in-memory cache, read-only tools; HTTPS via ALB+ACM or a Cloudflare tunnel |
| **D. AgentCore Gateway** (paid plan) — [guide](docs/guides/aws-deployment.md#3-path-b--agentcore-gateway-paid-plan) | hours | MCP for third-party agents with managed OAuth and tool policies | Gateway MCP-server target → `/mcp` with OAuth client credentials; app sets `MCP_REQUIRED_SCOPE` |

Checklist before anyone else connects:
- [ ] `create_order` removed or disabled (read-only release 1).
- [ ] HTTPS only; `app.security.enabled=true` with a real issuer (`JWT_ISSUER_URI`).
- [ ] OAuth (DCR/CIMD) or AgentCore Gateway in front of `/mcp` for Claude/ChatGPT connectors.
- [ ] Bedrock Guardrails in `BEDROCK` mode with a numbered version; rate limits (API Gateway usage plans / WAF).
- [ ] Logs without prompts or answers at INFO in QA/PROD; budget alarms for Bedrock usage.

Infrastructure as code (Terraform) and CI/CD (GitHub Actions with OIDC) are the next milestone ([`infra/`](infra/)).

## 9. Why this architecture

| Decision | Choice | Why | ADR |
|---|---|---|---|
| Language/framework | Java 25 + Spring Boot 4 + Spring AI | Same stack as typical enterprise APIs; typed tools; Spring Security, Actuator, Micrometer out of the box | [0001](docs/adr/0001-build-tool-maven.md) |
| LLM | Claude Haiku 4.5 on Amazon Bedrock (Converse + tool use) | Data stays in your AWS account; IAM instead of API keys; fast and cheap for tool routing | — (product decision; see [architecture](docs/architecture/architecture.md)) |
| Safety | Bedrock Guardrails on input and output + narrow tools + JWT | Defence in depth against prompt injection, PII leaks, excessive agency | [0004](docs/adr/0004-guardrails-defense-in-depth.md) |
| MCP | In-process, stateless Streamable HTTP | One deployable; reuses the API's validation and security; scales horizontally without sticky sessions | [0008](docs/adr/0008-mcp-server-stateless-and-agentcore-option.md) |
| MCP front door | AgentCore Gateway for external agents (hybrid) | Managed OAuth, tool policies and rate limits for third-party agents | [0009](docs/adr/0009-agentcore-gateway-role.md) |
| Compute | ECS Fargate ARM64 | Warm JVM (no cold starts), long tool loops, per-task IAM role, ~20% cheaper on Graviton | [0002](docs/adr/0002-compute-ecs-fargate.md) |
| Edge | API Gateway REST + WAF + VPC Link | Auth, throttling and attack filtering before the service | [0003](docs/adr/0003-api-gateway-rest-vpc-link.md) |
| Identity | IAM Identity Center (humans), task roles (workloads), OIDC (CI) | No long-lived keys anywhere | [0005](docs/adr/0005-aws-identity-and-credentials.md) |
| Local | Floci for AWS infra + real Bedrock (or Ollama offline) | Cheap local loop; Floci does not emulate Guardrails | [0006](docs/adr/0006-local-floci-hybrid.md) |
| Cache/memory | Valkey (ElastiCache Serverless) | Tool results and 24 h conversation memory shared by all tasks | [0007](docs/adr/0007-caching-strategy.md) |

### 9.1 Why Amazon Bedrock

The chat endpoint needs an LLM that can call tools. The project uses **Claude Haiku 4.5 through Amazon Bedrock**:

| Reason | What it gives you |
|---|---|
| **Data stays in your AWS account and region** | Prompts and answers are processed within AWS; important for companies that already host their data there |
| **IAM instead of API keys** | Task roles in ECS, IAM Identity Center for developers, CloudTrail audit — no secret key to leak |
| **Managed Guardrails** | Prompt-injection detection, PII masking, denied topics and content filters in Spanish and English, applied to input and output (`ApplyGuardrail`) |
| **Private networking** | VPC endpoints: traffic to the model never leaves the AWS network |
| **Choice of models** | Claude and other models behind the same Converse API; switch by configuration |
| **Pay per use** | No servers for the model; prompt caching lowers cost and latency |
| **Agent platform** | AgentCore Gateway can publish the MCP tools to external agents with OAuth and policies |

Alternatives and trade-offs: the **Anthropic API** directly is simpler (one API key) and gets new Claude features
first, but has no AWS IAM/VPC/Guardrails integration; **OpenAI or other providers** work through Spring AI with a
configuration change; **Ollama** (included as the offline profile) is free and private but slower and less accurate.
Remember that the **MCP path does not use Bedrock at all**: the AI client that connects brings its own model.

### 9.2 Why Floci, and when to use a real AWS account

[Floci](https://hub.docker.com/r/floci/floci) is a **local AWS emulator** that runs in Docker (`localhost:4566`). In
this project it provides **Secrets Manager** and **SSM Parameter Store** (seeded by `scripts/floci-init.sh`) and a
**Bedrock Runtime stub/proxy**, so the application starts with the same AWS SDK code it uses in QA/PROD — only the
endpoint changes (`app.aws.credentials-mode: FLOCI`).

| | **Floci (local emulator)** | **Real AWS account** |
|---|---|---|
| Cost | Free | Pay per use (Bedrock tokens, Guardrails, infrastructure) |
| Account / credentials | None (dummy `test/test` keys) | AWS account + IAM Identity Center login |
| Internet | Works offline | Required |
| Speed of the dev loop | Instant start/reset, repeatable data | Slower; shared state |
| Risk | No bills, no data leaving your PC | Misconfiguration can cost money or expose data |
| Fidelity | Approximate: real API shapes, but not every behaviour, limit or error of AWS | Exactly what QA/PROD will do |
| **Bedrock (Claude)** | **Stub** (fixed answer, no tool use) or **proxy to Ollama** — no real Claude | Real Claude with tool use |
| **Bedrock Guardrails** | **Not emulated** (the app uses its local guardrail) | Real Guardrails |
| IAM permissions | Not enforced like AWS | Enforced — finds missing permissions early |
| AgentCore Gateway | Control plane only (data plane is a stub) | Real |

**Use Floci when** you develop the REST API, the MCP tools or the configuration; run automated tests and CI; work
offline; demo the MCP path to another Claude account; or don't have (or don't want to spend) an AWS budget.

**Use a real AWS account when** you need real Claude answers and tool-calling quality, real Guardrails behaviour,
IAM/VPC/permission validation, performance or cost measurements, or any QA/PROD deployment.

The recommended hybrid (ADR-0006): **Floci for the infrastructure + real Bedrock only for the AI calls** (profile
`local`), or Floci + Ollama when you have no AWS account (profile `local,local-offline`).

## 10. When to use it (and when not)

**Good fit**
- You already run **Java/Spring REST APIs** and want natural language and MCP access **without a second service or
  language**.
- **Regulated or enterprise** contexts: data must stay in your AWS account, you need IAM, audit, guardrails, private
  networking.
- Several consumers at once: your own frontends (chat endpoint) **and** external AI agents (MCP).
- Steady traffic and long tool loops where a warm JVM beats cold starts.

**Probably not the best fit**
- A quick prototype or hackathon: Python or TypeScript MCP SDKs get you there faster.
- Spiky, very low traffic where scale-to-zero matters more than latency: consider Lambda/serverless or AgentCore Runtime.
- Your API is not on the JVM and you don't want Java: build the MCP server in your API's language.
- You only need to expose an existing OpenAPI as MCP tools, with no custom logic: a no-code gateway (OpenAPI → MCP) may
  be enough.

## 11. Comparison with other languages and MCP approaches

### 11.1 Language / SDK
Official MCP SDK tiers (from [modelcontextprotocol.io/docs/sdk](https://modelcontextprotocol.io/docs/sdk)):
Tier 1 TypeScript, Python, C#, Go, Rust, Ruby · Tier 2 **Java** (used here via Spring AI) · Tier 3 Swift, PHP, Kotlin.

| Option | Advantages | Disadvantages |
|---|---|---|
| **Java + Spring AI (this project)** | Same runtime and team as Spring APIs; strong typing; Spring Security/Actuator/Micrometer; `@Tool` annotations turn methods into MCP tools; mature ops on AWS | JVM memory/startup (mitigated by Fargate warm tasks); newest MCP spec features usually land first in Tier 1 SDKs; Spring AI evolves fast (pin versions) |
| TypeScript (official SDK) | Reference implementation, newest features first, huge ecosystem, ideal for edge/serverless | A separate service next to a Java API; duplicated DTOs/validation |
| Python (official SDK / FastMCP) | Fastest to prototype; great for data/ML teams | Separate service; weaker typing and throughput for high-traffic APIs |
| C# / .NET | Tier 1; natural for .NET shops | Same "separate service" trade-off if your API is Java |
| Go / Rust | Small binaries, low memory, fast cold starts | Fewer AI-framework conveniences; more code for tool schemas and guardrails |

### 11.2 Implementation style
| Style | Advantages | Disadvantages |
|---|---|---|
| **In-process MCP inside the API service (this)** | No extra network hop; reuses validation, security and observability; one deployable | MCP scales with the API; coupling (mitigated: tools are a thin layer over a gateway interface) |
| Separate MCP server calling the REST API | Independent deploy and scaling; any language | Extra hop and latency; duplicated contracts |
| No-code gateway (e.g. AgentCore Gateway OpenAPI target) | Zero code: `openapi.yaml` → tools | Less control over tool descriptions, guardrails and business rules |
| Serverless MCP (Lambda / Workers) | Pay per use, scale to zero | Cold starts, execution time limits for long tool loops |
| Managed agent runtime (AgentCore Runtime) | Session isolation, consumption pricing | Newer, more vendor lock-in, less control over the JVM |
| Local stdio server | Simplest for one developer's desktop | Not shareable; no multi-user auth |

## 12. Configuration, profiles and AWS identity

| Profile | LLM | Guardrail | Secrets | AWS identity | Swagger UI |
|---|---|---|---|---|---|
| `local` | real Bedrock | LOCAL or BEDROCK | Floci | IAM Identity Center profile | on |
| `local,local-offline` | Ollama | LOCAL | Floci | none | on |
| `local,floci-bedrock` | Floci stub | LOCAL | Floci | none | on |
| **`aws`** (low cost) | Bedrock | BEDROCK (numbered version) | env vars | ECS task role | on (toggle `API_DOCS_ENABLED`) |
| `qa` | Bedrock (VPC endpoint) | BEDROCK (numbered version) | ECS secrets → env | ECS task role | on (JWT for the API) |
| `prod` | Bedrock (VPC endpoint) | BEDROCK (numbered version) | ECS secrets → env | ECS task role | off |

QA/PROD connection to AWS — **no keys**: the ECS task role provides temporary credentials (`credentials-mode: DEFAULT`)
with least privilege (model/inference-profile ARNs, guardrail ARN, app secret). Secrets: Secrets Manager → task
definition `secrets` → env vars. CI/CD: GitHub Actions OIDC → per-environment deploy role. Humans: IAM Identity Center.
See [ADR-0005](docs/adr/0005-aws-identity-and-credentials.md). Environment variables: [`.env.example`](.env.example).

## 13. Tests, project structure, security

```bash
./mvnw verify          # Windows: mvnw.cmd verify — unit + integration tests (no AWS, no Docker needed)
```
The integration test boots the whole app and checks the REST API, the MCP `tools/list` and the generated OpenAPI.

```
src/main/java/io/github/adalberto/bedrockmcp/
├── chat/        POST /api/v1/chat — ChatService (Bedrock Converse + tools + memory)
├── tools/       @Tool methods = MCP tools (search_products, get_product, create_order)
├── catalog/     sample REST API (replace with yours)
├── backend/     typed client used by the tools to call the REST API
├── guardrail/   Bedrock / local / no-op guardrail implementations
├── config/      security, OpenAPI, MCP tools, AWS clients, cache, properties
└── web/         RFC 9457 error handling
docs/  api/ (OpenAPI, Swagger page, requests.http) · architecture/ · adr/ · runbooks/
```

Security notes: public repository — never commit secrets, credentials or AWS account ids. Report vulnerabilities as
described in [SECURITY.md](SECURITY.md).

License: [Apache-2.0](LICENSE).
