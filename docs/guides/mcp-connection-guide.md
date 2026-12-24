# Getting started and connecting to the MCP server

> Back to the [README](../../README.md) · Related: [local demo with Floci + Cloudflare](local-demo.md) ·
> [AWS deployment](aws-deployment.md) · [API documentation](../api/openapi.yaml)

This guide takes you from an empty machine to **another person using your API in natural language through MCP**,
from Claude (desktop or web), from another AI client, or from their own application.

| Part | You will… |
|---|---|
| **[0. Quick start: run it, get the MCP URL, use it from Claude Desktop](#0-quick-start-run-it-get-the-mcp-url-use-it-from-claude-desktop)** | **The whole flow in 10 minutes** |
| [1. How it fits together](#1-how-it-fits-together) | Understand who does what |
| [2. Start the environment locally](#2-start-the-environment-locally) | Run Floci, Valkey, Ollama and the app |
| [3. Check that it works](#3-check-that-it-works-locally) | Health, REST API, Swagger, MCP Inspector |
| [4. Publish it with Cloudflare](#4-publish-it-with-cloudflare) | Get a public HTTPS URL |
| [5. What a client needs (connection card)](#5-what-a-client-needs--the-connection-card) | The data you hand to a new user |
| [6. Connect Claude](#6-connect-claude-desktop-web-and-claude-code) | Claude Desktop / claude.ai / Claude Code |
| [7. Connect other AI clients](#7-connect-other-ai-clients) | ChatGPT, Cursor, VS Code, MCP Inspector |
| [8. Connect your own application or frontend](#8-connect-your-own-application-or-frontend) | Chat endpoint or MCP client SDKs |
| [9. Onboard a new user](#9-onboard-a-new-user--checklist) | Step-by-step checklist |
| [10. Publish for real (stable and secure)](#10-publish-for-real-stable-and-secure) | Stable URL, authentication, AWS |
| [11. Troubleshooting](#11-troubleshooting) | Common problems |

---

## 0. Quick start: run it, get the MCP URL, use it from Claude Desktop

This is the shortest path for a demo: **you** run the system on your PC and publish it; **another person** uses it
from Claude Desktop (or claude.ai, or ChatGPT). Details for every step are in the sections below.

### 0.1 You — start the application (terminal 1)

Prerequisites installed once: JDK 25, Docker Desktop, Git, cloudflared (see [§2.1](#21-install-once)).

1. Open **Docker Desktop** and wait until it says *Running*.
2. Open **Git Bash** in the project and use JDK 25 for this terminal only (your default Java is not changed):
   ```bash
   cd /c/dev/Claude/bedrock-mcp-springboot            # your project folder
   export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-25.0.5.1+2"   # your JDK 25 folder
   export PATH="$JAVA_HOME/bin:$PATH"
   java -version                                        # must say 25
   ```
3. Start the local infrastructure (Floci = local AWS emulator, Valkey = cache, Ollama = local LLM for the chat):
   ```bash
   docker compose --profile offline up -d
   docker exec ollama ollama pull qwen3:8b             # first time only (~5 GB)
   docker compose ps                                   # floci, valkey, ollama "running"
   ```
4. Start the application in **read-only** mode (nobody can create orders through the demo):
   ```bash
   SPRING_PROFILES_ACTIVE=local,local-offline CREATE_ORDER_ENABLED=false ./mvnw spring-boot:run
   ```
   Wait for `Tomcat started on port 8080` and `Started BedrockMcpApplication`. **Keep this terminal open** — closing
   it or pressing `Ctrl+C` stops the app.

   Alternatives: after `./mvnw verify` you can run the built jar with
   `SPRING_PROFILES_ACTIVE=local,local-offline CREATE_ORDER_ENABLED=false java -jar target/app.jar`; from IntelliJ run
   `BedrockMcpApplication` with active profiles `local,local-offline` and the env var `CREATE_ORDER_ENABLED=false`.
   PowerShell: `$env:SPRING_PROFILES_ACTIVE="local,local-offline"; $env:CREATE_ORDER_ENABLED="false"; .\mvnw.cmd spring-boot:run`.

5. Check it in a **second** terminal and in the browser:
   ```bash
   curl http://localhost:8080/actuator/health                       # {"status":"UP"}
   curl "http://localhost:8080/api/v1/products?category=camping"
   ```
   Browser: <http://localhost:8080/swagger-ui.html>

### 0.2 You — get the public MCP URL (terminal 2)

```bash
cloudflared tunnel --url http://localhost:8080
```
The output contains a line like:
```text
Your quick Tunnel has been created! Visit it at:
https://river-blue-sample-words.trycloudflare.com
```
Add **`/mcp`** at the end → your MCP URL is `https://river-blue-sample-words.trycloudflare.com/mcp`.
**Keep this terminal open too.** Each time you restart `cloudflared` you get a **new** URL.

Verify it from outside (any machine or another network):
```bash
curl -s https://river-blue-sample-words.trycloudflare.com/mcp \
  -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream" \
  -H "MCP-Protocol-Version: 2025-06-18" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
```
The answer lists `search_products`, `get_product` and `create_order` (the last one refuses to run in read-only mode).

### 0.3 You — send the URL

For this demo **the URL is the only thing the other person needs**:
- the client discovers the tools by itself (it calls `tools/list` when it connects and gets each tool's description
  and parameters);
- there is no authentication in the demo;
- Claude and ChatGPT already speak MCP over HTTP (transport and headers are handled by the client).

Send it through a private channel, for example:
```text
MCP server: https://river-blue-sample-words.trycloudflare.com/mcp   (no authentication — please don't share it)
Available today until 18:00. Read-only.
Try: "Which camping products are in stock and how much do they cost?"
```
Extra data (client id, secret, token URL, scope) is needed **only** when the server requires authentication, e.g. the
AWS profile — see [§5](#5-what-a-client-needs--the-connection-card).

### 0.4 The other person — use it from Claude Desktop (or claude.ai)

1. Open Claude (desktop app or web).
2. Go to **Settings / Customize → Connectors → Add custom connector**.
3. Fill in:
   - **Name:** `bedrock-mcp-demo`
   - **Remote MCP server URL:** `https://river-blue-sample-words.trycloudflare.com/mcp`
   - leave the advanced OAuth fields empty (the demo has no authentication).
4. Click **Add**. Claude connects and shows the tools `search_products`, `get_product`, `create_order`.
5. Open a **new chat**, open the tools menu (the **+** button / *Search and tools*) and **enable** `bedrock-mcp-demo`.
6. Ask in natural language, for example:
   - *"Which camping products are in stock and how much do they cost?"*
   - *"Give me the details of product P-100."*
   - *"¿Qué zapatillas para correr tienen y cuánto cuestan?"*
7. The first time, Claude may ask for **permission to use a tool** → click *Allow*. Claude calls your PC, receives the
   JSON and answers in plain language; the chat shows which tool it used and with which arguments.

Custom connectors depend on the person's Claude plan; in Team/Enterprise organizations an owner may have to allow them.

### 0.5 The other person — use it from ChatGPT (alternative)

ChatGPT connects custom MCP servers through **developer mode** (availability depends on the plan; menus change often —
see [OpenAI's guide](https://developers.openai.com/api/docs/guides/developer-mode)):
1. **Settings → Apps & Connectors → Advanced settings → Developer mode** (turn on).
2. In **Apps & Connectors** click **Create**: name `bedrock-mcp-demo`, **MCP Server URL** = the `/mcp` URL,
   **Authentication: No authentication**; accept the unverified-server notice.
3. In a new chat choose **Developer mode** in the tools selector, enable the connector, and ask the same questions.
   ChatGPT usually asks for confirmation before each tool call.

### 0.6 If it doesn't work / when you finish

- Both terminals (app and `cloudflared`) must stay open and the PC awake.
- The URL must start with `https://` and end with `/mcp`.
- If the connector cannot be added, run the `tools/list` curl from §0.2: if it fails, the problem is the app or the
  tunnel, not Claude/ChatGPT.
- New tunnel = new URL: the other person must remove the connector and add it again with the new URL.
- To stop everything: `Ctrl+C` in both terminals, then `docker compose --profile offline down`.

---

## 1. How it fits together

```mermaid
flowchart LR
  subgraph Clients["Who uses it"]
    CD["Claude Desktop / claude.ai<br/>(custom connector)"]
    CC["Claude Code · Cursor · VS Code<br/>ChatGPT developer mode"]
    APP["Your app / frontend"]
  end
  CF["Public HTTPS URL<br/>Cloudflare tunnel (demo)<br/>or AWS (production)"]
  subgraph PC["Your machine (or AWS)"]
    SVC["bedrock-mcp-springboot :8080<br/>/mcp · /api/v1/chat · /api/v1/products"]
    DOCK["Docker: Floci · Valkey · Ollama"]
  end
  CD -->|MCP| CF
  CC -->|MCP| CF
  APP -->|"MCP or POST /api/v1/chat"| CF
  CF --> SVC --- DOCK
```

Two ways to talk to the system in natural language:

| Way | Who understands the question | Best for |
|---|---|---|
| **MCP** — `POST /mcp` | **The client's own AI model** (Claude, ChatGPT…). Your server only runs the tools | AI assistants and agents |
| **Chat** — `POST /api/v1/chat` | **This server's model** (Bedrock Claude, or Ollama locally), with guardrails | Frontends and apps without an LLM |

Tools exposed over MCP:

| Tool | Input | Returns | Side effect |
|---|---|---|---|
| `search_products` | `query` (text, optional), `category` (`footwear` \| `apparel` \| `camping`, optional) | Up to 20 products | None |
| `get_product` | `productId` (format `P-123`) | One product with price and stock | None |
| `create_order` | `productId`, `quantity` (1–10) | The created order | **Creates an order** — disable for public demos (`CREATE_ORDER_ENABLED=false`) |

---

## 2. Start the environment locally

### 2.1 Install once
| Tool | Why | Check |
|---|---|---|
| JDK 25 (Temurin recommended; can coexist with other JDKs) | Build and run | `java -version` |
| Docker Desktop | Floci, Valkey, Ollama | `docker compose version` |
| Git | Clone | `git --version` |
| cloudflared | Public URL (section 4) | `cloudflared --version` |
| Node.js 18+ (optional) | MCP Inspector, `mcp-remote` | `node -v` |

Install cloudflared: Windows `winget install --id Cloudflare.cloudflared` (or the `.msi` from
[GitHub releases](https://github.com/cloudflare/cloudflared/releases)) · macOS `brew install cloudflared` · Linux
[pkg.cloudflare.com](https://pkg.cloudflare.com/).

Using JDK 25 only in the current terminal (your default JDK stays unchanged):
```bash
# Git Bash (Windows)
export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-25.x.x"   # your folder
export PATH="$JAVA_HOME/bin:$PATH"
```
```powershell
# PowerShell
$env:JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-25.x.x"; $env:Path="$env:JAVA_HOME\bin;$env:Path"
```

### 2.2 Get the code and build
```bash
git clone https://github.com/silveiraSoft/bedrock-mcp-springboot.git
cd bedrock-mcp-springboot
./mvnw verify                       # Windows cmd/PowerShell: mvnw.cmd verify — must end with BUILD SUCCESS
```

### 2.3 Start the infrastructure (no AWS account needed)
```bash
docker compose --profile offline up -d
docker exec ollama ollama pull qwen3:8b       # first time only (~5 GB); needed only for /api/v1/chat
docker compose ps                              # floci, valkey, ollama up; floci-init exited (0)
```
- **Floci** (`:4566`) emulates AWS locally (Secrets Manager, SSM, Bedrock stub) so the app runs its AWS code without
  an account. Why and when to use it: [README §9.2](../../README.md#92-why-floci-and-when-to-use-a-real-aws-account).
- **Valkey** (`:6379`) caches tool results. **Ollama** (`:11434`) is the local LLM for the chat endpoint.

### 2.4 Start the application (read-only for sharing)
```bash
# Git Bash / Linux / macOS
SPRING_PROFILES_ACTIVE=local,local-offline CREATE_ORDER_ENABLED=false ./mvnw spring-boot:run
```
```powershell
# PowerShell
$env:SPRING_PROFILES_ACTIVE="local,local-offline"; $env:CREATE_ORDER_ENABLED="false"; .\mvnw.cmd spring-boot:run
```
Want real Claude on Bedrock for the chat endpoint? Use profile `local` after `aws sso login`
([runbook](../runbooks/aws-sso-setup.md)). The MCP path does not need it.

---

## 3. Check that it works locally

```bash
curl http://localhost:8080/actuator/health                         # {"status":"UP"}
curl "http://localhost:8080/api/v1/products?category=camping"      # JSON list
curl -X POST http://localhost:8080/api/v1/chat -H "Content-Type: application/json" \
     -d '{"message":"Which camping products are in stock?"}'        # natural-language answer
```
- **Swagger UI:** <http://localhost:8080/swagger-ui.html> — all REST endpoints, try them out.
- **MCP Inspector** (see exactly what an AI client gets):
  ```bash
  npx @modelcontextprotocol/inspector
  ```
  Transport *Streamable HTTP* · URL `http://localhost:8080/mcp` → *Connect* → *Tools* → `search_products` → *Run*.
- **Raw MCP call:**
  ```bash
  curl -s http://localhost:8080/mcp -H "Content-Type: application/json" \
    -H "Accept: application/json, text/event-stream" -H "MCP-Protocol-Version: 2025-06-18" \
    -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
  ```

---

## 4. Publish it with Cloudflare

Claude.ai, Claude Desktop connectors and other cloud clients connect **from the internet**, so `localhost` is not
enough. A Cloudflare tunnel gives your local app a public HTTPS address without opening ports on your router.

In a second terminal (keep the app running):
```bash
cloudflared tunnel --url http://localhost:8080
```
It prints `https://<random-words>.trycloudflare.com`. Your MCP URL is **`https://<random-words>.trycloudflare.com/mcp`**.

Check it from any machine:
```bash
curl https://<random-words>.trycloudflare.com/actuator/health
```

| Tunnel type | Cost | Account | URL | Use for |
|---|---|---|---|---|
| **Quick tunnel** (above) | Free | Not needed | Random, **changes every run** | Demos, tests |
| Named tunnel | Free Cloudflare plan | Free account + **your own domain** on Cloudflare | Stable, e.g. `https://mcp.yourdomain.com` | Longer-lived sharing |

Quick-tunnel limits: 200 concurrent requests, no Server-Sent Events, no uptime guarantee
([TryCloudflare](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/do-more-with-tunnels/trycloudflare/)).
This MCP server is stateless and answers with plain JSON responses, which works through quick tunnels. Your PC must stay
on while others use it.

---

## 5. What a client needs — the connection card

Give every new user (or application) this information:

| Item | Local demo (tunnel) | AWS (profile `aws`) |
|---|---|---|
| **MCP server URL** | `https://<random-words>.trycloudflare.com/mcp` | `https://<your-host>/mcp` (or the AgentCore Gateway URL) |
| **Transport** | Streamable HTTP (`POST`, JSON-RPC 2.0), stateless | same |
| **Authentication** | None (keep the URL private) | `Authorization: Bearer <access token>` from Cognito; scope `MCP_REQUIRED_SCOPE` (e.g. `bedrock-mcp/tools.read`) |
| **How to get a token** | — | Machine clients: OAuth client credentials (client id + secret + token URL). Users: OAuth sign-in (authorization server announced at `/.well-known/oauth-protected-resource/mcp`) |
| **Headers** (for raw HTTP) | `Content-Type: application/json`, `Accept: application/json, text/event-stream`, `MCP-Protocol-Version: 2025-06-18` | same + `Authorization` |
| **Tools** | `search_products`, `get_product` (and `create_order` if enabled) | same |
| **Write operations** | Off (`CREATE_ORDER_ENABLED=false`) | Off by default in `aws` |
| **API reference** | `https://<random-words>.trycloudflare.com/swagger-ui.html` | `https://<your-host>/swagger-ui.html` (if `API_DOCS_ENABLED=true`) |
| **Availability** | While your PC and the tunnel run | As deployed |

Template to send (fill in):
```text
MCP server: https://________________/mcp
Transport: Streamable HTTP
Auth: none | Bearer token (scope bedrock-mcp/tools.read), client id ________ (secret sent separately)
Tools: search_products, get_product
Valid until: ____________
Try asking: "Which camping products are in stock and how much do they cost?"
```

---

## 6. Connect Claude (desktop, web and Claude Code)

### 6.1 Claude Desktop or claude.ai — custom connector (remote MCP)
For a server with **no authentication** (local demo) or with **OAuth** that Claude supports:
1. Open **Settings / Customize → Connectors → Add custom connector**.
2. Name: `bedrock-mcp` · Remote MCP server URL: the URL from the connection card.
3. Save, then enable the connector in a chat (tools menu) and ask a question.

Requirements and notes:
- The URL must be **public HTTPS** — Claude connects from Anthropic's cloud, so `localhost` will not work.
- Connector authentication supported by Claude: **none**, or **OAuth 2.0** with Dynamic Client Registration (DCR) or
  Client ID Metadata Documents (CIMD); each user signs in. Claude does not use machine-to-machine client credentials
  for connectors ([docs](https://claude.com/docs/connectors/building/authentication)).
- Custom connectors depend on the user's Claude plan; in Team/Enterprise organizations an owner may need to add or
  allow the connector.

### 6.2 Claude Desktop with a Bearer token (config file + `mcp-remote` bridge)
When your server needs a static Bearer token (e.g. AWS profile with Cognito client credentials) you can run the
community bridge [`mcp-remote`](https://www.npmjs.com/package/mcp-remote) locally. Edit Claude Desktop's config
(*Settings → Developer → Edit config*, file `claude_desktop_config.json`) and restart Claude Desktop:
```json
{
  "mcpServers": {
    "bedrock-mcp": {
      "command": "npx",
      "args": ["-y", "mcp-remote", "https://<your-host>/mcp", "--header", "Authorization:Bearer ${MCP_TOKEN}"],
      "env": { "MCP_TOKEN": "<access token>" }
    }
  }
}
```
Tokens expire (Cognito default: 1 hour); refresh and restart, or prefer OAuth connectors for end users.

### 6.3 Claude Code (CLI)
```bash
# no auth (local demo)
claude mcp add --transport http bedrock-mcp https://<random-words>.trycloudflare.com/mcp
# with a token
claude mcp add --transport http bedrock-mcp https://<your-host>/mcp --header "Authorization: Bearer $MCP_TOKEN"
claude      # then ask: "Which running shoes do you have and what do they cost?"
```

---

## 7. Connect other AI clients

| Client | Where to configure | Value |
|---|---|---|
| **ChatGPT** (developer mode) | Settings → Apps & Connectors → Advanced → Developer mode → create connector | MCP URL; auth none or OAuth ([OpenAI docs](https://developers.openai.com/api/docs/guides/developer-mode)) |
| **Cursor** | `.cursor/mcp.json` (project) or global settings | `{"mcpServers":{"bedrock-mcp":{"url":"https://<host>/mcp","headers":{"Authorization":"Bearer <token>"}}}}` |
| **VS Code** (Copilot agent mode) | `.vscode/mcp.json` | `{"servers":{"bedrock-mcp":{"type":"http","url":"https://<host>/mcp","headers":{"Authorization":"Bearer <token>"}}}}` |
| **MCP Inspector** | `npx @modelcontextprotocol/inspector` | Streamable HTTP + URL (+ Authorization header in the auth section) |

Omit `headers` for the unauthenticated local demo. Client settings change over time — check each client's docs if a
screen looks different.

---

## 8. Connect your own application or frontend

### 8.1 Option A — natural language without an LLM in your app: `POST /api/v1/chat`
Your frontend sends text and gets an answer; the server does the AI, the tool calls and the guardrails.
```javascript
const res = await fetch("https://<host>/api/v1/chat", {
  method: "POST",
  headers: { "Content-Type": "application/json" /*, Authorization: `Bearer ${token}` on AWS */ },
  body: JSON.stringify({ message: "Which camping products are in stock?" })
});
const { answer, conversationId } = await res.json();   // send conversationId back to continue the conversation
```
Contract: [`docs/api/openapi.yaml`](../api/openapi.yaml) (`ChatRequest` / `ChatResponse`).

### 8.2 Option B — your app has its own LLM/agent: use MCP
Your agent connects to `/mcp`, lists the tools, gives them to its model and executes the calls the model makes.

**TypeScript** (`npm i @modelcontextprotocol/sdk`):
```typescript
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";

const transport = new StreamableHTTPClientTransport(new URL("https://<host>/mcp"), {
  requestInit: { headers: { /* Authorization: `Bearer ${token}` */ } }
});
const client = new Client({ name: "my-app", version: "1.0.0" });
await client.connect(transport);

const { tools } = await client.listTools();                       // give these to your LLM
const result = await client.callTool({ name: "search_products", arguments: { query: "tent" } });
console.log(result.content);
```

**Python** (`pip install mcp`):
```python
import asyncio
from mcp import ClientSession
from mcp.client.streamable_http import streamablehttp_client

async def main():
    async with streamablehttp_client("https://<host>/mcp", headers={}) as (read, write, _):
        async with ClientSession(read, write) as session:
            await session.initialize()
            tools = await session.list_tools()
            result = await session.call_tool("get_product", {"productId": "P-100"})
            print(result.content)

asyncio.run(main())
```

**Java / Spring**: add Spring AI's MCP client starter (`spring-ai-starter-mcp-client`), configure the Streamable HTTP
connection to `https://<host>/mcp`, and pass the discovered tool callbacks to your `ChatClient`. See the
[Spring AI MCP client docs](https://docs.spring.io/spring-ai/reference/api/mcp/mcp-client-boot-starter-docs.html).

**Plain HTTP** (any language): send JSON-RPC 2.0 with the headers from the connection card — `initialize` (optional
for this stateless server), `tools/list`, `tools/call` (examples in §3 and [`requests.http`](../api/requests.http)).

**Claude API:** Anthropic's Messages API can also call a remote MCP server for you through its MCP connector feature;
it needs the same public URL and token. See Anthropic's documentation.

---

## 9. Onboard a new user — checklist

**You (owner)**
1. Decide the access level: read-only (`CREATE_ORDER_ENABLED=false`) unless they must create orders.
2. Start the environment (§2) and publish it (§4 for a demo, §10 for real use).
3. For authenticated setups: create their access — a Cognito **user** (OAuth sign-in) or an **app client** (client
   credentials) with scope `bedrock-mcp/tools.read`.
4. Send the **connection card** (§5); send secrets through a separate, private channel.
5. Tell them the validity window (quick-tunnel URLs change each run).

**The new user**
1. Pick a client: Claude Desktop/web (§6.1), Claude Desktop with token (§6.2), Claude Code (§6.3), another AI client
   (§7) or their own app (§8).
2. Paste the MCP URL (and token or sign in).
3. Test with a simple question: *"List the camping products and their prices."*
4. If something fails, check §11 and send you the exact error.

---

## 10. Publish for real (stable and secure)

| Need | Recommended setup | Guide |
|---|---|---|
| Stable URL from your PC | Named Cloudflare tunnel with your domain | [Cloudflare Tunnel docs](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/) |
| Always-on, low cost (AWS free plan) | Profile `aws`: one ECS Fargate task + Cognito + Bedrock, HTTPS via ALB or tunnel | [AWS deployment — path A](aws-deployment.md#2-path-a--low-cost-works-on-the-free-plan) |
| Third-party agents with managed OAuth and tool policies (AWS paid plan) | Amazon Bedrock AgentCore Gateway in front of `/mcp` | [AWS deployment — path B](aws-deployment.md#3-path-b--agentcore-gateway-paid-plan) |
| Full production | API Gateway + WAF + ECS + AgentCore Gateway (`qa`/`prod` profiles) | [Architecture](../architecture/architecture.md) |

Authentication per client type:

| Client | Works with |
|---|---|
| Claude.ai / Claude Desktop **custom connector** | No auth (demos) or OAuth with DCR/CIMD (set `MCP_RESOURCE_URL` and `MCP_AUTHORIZATION_SERVERS`, or use AgentCore Gateway) |
| Claude Desktop via `mcp-remote`, Claude Code, Cursor, VS Code, your apps | Bearer token header (Cognito client credentials or user token) |
| ChatGPT developer mode | No auth or OAuth |

Before anyone outside your team connects:
- [ ] HTTPS only; `SPRING_PROFILES_ACTIVE=aws` (JWT required) or AgentCore Gateway in front.
- [ ] `MCP_REQUIRED_SCOPE` set; separate client per consumer so you can revoke one without affecting others.
- [ ] `CREATE_ORDER_ENABLED=false` unless writes are intended and confirmed by the user in the conversation.
- [ ] Bedrock Guardrails in `BEDROCK` mode; budgets and rate limits.
- [ ] Never expose real customer data through an unauthenticated tunnel.

---

## 11. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `./mvnw: command not found` (Git Bash) / `mvnw.cmd` not found | Run from the project folder; Git Bash uses `./mvnw`, cmd/PowerShell use `mvnw.cmd` / `.\mvnw.cmd` |
| Build fails on Java version | Use JDK 25 in that terminal (§2.1) |
| Connection refused `:6379` / `:4566` | `docker compose --profile offline up -d` |
| Tunnel URL returns 502/1033 | The app is not running on `:8080` |
| Claude: "couldn't connect" | URL must end in `/mcp`, be HTTPS and reachable; test `tools/list` with curl through the same URL |
| `401 Unauthorized` | Missing/expired token; read `WWW-Authenticate` for the metadata URL |
| `403 Forbidden` on `/mcp` | Token lacks the scope in `MCP_REQUIRED_SCOPE` |
| `HTTP 429` through the quick tunnel | Quick-tunnel limit; use a named tunnel or AWS |
| `create_order is disabled…` | Expected in read-only mode |
| Chat endpoint slow locally | Ollama on CPU; MCP path is unaffected |
