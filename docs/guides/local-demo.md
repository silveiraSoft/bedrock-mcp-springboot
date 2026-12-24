# Local demo: run on your PC with Floci and share it with another Claude account (Cloudflare Tunnel)

> 🇪🇸 [Versión en español](local-demo.es.md) · Back to the [README](../../README.md)

Goal: run **bedrock-mcp-springboot** on your computer and let **another person** use it from **their own Claude
account** (or any MCP client) through a temporary public HTTPS URL. No AWS account is required.

```mermaid
flowchart LR
  P["Other person's Claude<br/>(claude.ai / Desktop)"] -->|HTTPS /mcp| CF["Cloudflare quick tunnel<br/>https://random.trycloudflare.com"]
  CF -->|outbound connection<br/>from your PC| APP["Your PC: Spring Boot :8080<br/>/mcp · /api/v1/* · /swagger-ui.html"]
  APP --- D["Docker: Floci :4566 · Valkey :6379 · Ollama :11434"]
```

Their Claude is the AI model on the MCP path: it understands the question and calls your tools. Your PC only executes
the tool calls against the REST API, so **Bedrock is not needed for this demo**.

---

## 1. Prerequisites (once)

| Tool | Install | Check |
|---|---|---|
| JDK 25 | Temurin/Corretto installer | `java -version` |
| Docker Desktop | docker.com | `docker compose version` |
| Git | git-scm.com (Windows: Git for Windows) | `git --version` |
| **cloudflared** | Windows: `winget install --id Cloudflare.cloudflared` (or the `.msi` from [GitHub releases](https://github.com/cloudflare/cloudflared/releases)) · macOS: `brew install cloudflared` · Linux: [pkg.cloudflare.com](https://pkg.cloudflare.com/) or the `.deb`/`.rpm` from GitHub releases | `cloudflared --version` |
| Node.js 18+ *(optional)* | nodejs.org | `node -v` (for MCP Inspector) |

```bash
git clone https://github.com/silveiraSoft/bedrock-mcp-springboot.git
cd bedrock-mcp-springboot
```

## 2. Start the local infrastructure (Floci, Valkey, Ollama)

```bash
docker compose --profile offline up -d
docker exec ollama ollama pull qwen3:8b        # first time only, ~5 GB
docker compose ps                               # floci, valkey, ollama running; floci-init "exited (0)"
```

| Container | Role |
|---|---|
| **floci** (`:4566`) | Local AWS emulator: Secrets Manager and SSM Parameter Store for the app, and a Bedrock stub/proxy |
| **floci-init** | One-shot: creates the app secret and a sample parameter in Floci, then exits |
| **valkey** (`:6379`) | Cache for tool results and chat memory (Redis-compatible) |
| **ollama** (`:11434`) | Local LLM, used only by `/api/v1/chat` in the offline profile |

## 3. Choose how the chat endpoint gets its AI

The MCP endpoint does not need any of these. They only matter if you also want to show `/api/v1/chat`.

| Mode | Profiles | Needs | Result |
|---|---|---|---|
| **A. Offline (free)** — recommended for the demo | `local,local-offline` | Docker only | Ollama answers and calls the tools; local guardrail |
| B. Real Claude on Bedrock | `local` | AWS account + `aws sso login` ([runbook](../runbooks/aws-sso-setup.md)) | Real Claude + optional real Guardrails; pay-per-use |
| C. Floci Bedrock stub | `local,floci-bedrock` | Docker only | Fixed answer, no tool use — only for wiring tests |

## 4. Run the application (read-only)

For any public demo, **disable `create_order`** so nobody can create orders through your tunnel.

```bash
# Linux / macOS
SPRING_PROFILES_ACTIVE=local,local-offline CREATE_ORDER_ENABLED=false ./mvnw spring-boot:run
```
```bat
:: Windows (cmd)
set SPRING_PROFILES_ACTIVE=local,local-offline
set CREATE_ORDER_ENABLED=false
mvnw.cmd spring-boot:run
```
```powershell
# Windows (PowerShell)
$env:SPRING_PROFILES_ACTIVE="local,local-offline"; $env:CREATE_ORDER_ENABLED="false"; .\mvnw.cmd spring-boot:run
```

Check locally:
```bash
curl http://localhost:8080/actuator/health                       # {"status":"UP"}
curl "http://localhost:8080/api/v1/products?category=camping"
```
Swagger UI: <http://localhost:8080/swagger-ui.html>.

## 5. Open the tunnel (Cloudflare quick tunnel)

In a **second terminal** (keep the app running):
```bash
cloudflared tunnel --url http://localhost:8080
```
cloudflared prints a URL like `https://words-words-words.trycloudflare.com`. That is your public address while the
command runs. Test it from any machine:
```bash
curl https://<your-subdomain>.trycloudflare.com/actuator/health

curl -s https://<your-subdomain>.trycloudflare.com/mcp -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" -H "MCP-Protocol-Version: 2025-06-18" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
```
You can also share `https://<your-subdomain>.trycloudflare.com/swagger-ui.html` so the other person sees the API docs.

## 6. The other person connects from their Claude account

1. In Claude (web or desktop): **Settings / Customize → Connectors → Add custom connector**.
2. Name: `bedrock-mcp-demo` · URL: `https://<your-subdomain>.trycloudflare.com/mcp` · no authentication.
3. Enable the connector in a chat and ask, for example:
   - *"Which camping products are in stock and how much do they cost?"*
   - *"¿Qué zapatillas para correr tienen y cuál es su precio?"*
4. Claude calls `search_products` / `get_product` on your PC and answers in natural language.

Custom connectors depend on the person's Claude plan and, in Team/Enterprise organizations, on what the owner allows.
Other MCP clients (ChatGPT developer mode, Cursor, VS Code, MCP Inspector) and your own applications use the same URL —
see the [MCP connection guide](mcp-connection-guide.md) for each client's settings and code examples.

## 7. Is the tunnel free?

| Option | Cost | Account | Limits |
|---|---|---|---|
| **Quick tunnel** (`cloudflared tunnel --url …`, this guide) | **Free** | **Not needed** | Random URL that **changes every run**; 200 in-flight requests (then HTTP 429); **no Server-Sent Events (SSE)**; no uptime guarantee; intended for testing and development only |
| Named tunnel (stable hostname) | Included in Cloudflare's **free** Zero Trust plan ($0, up to 50 users) | Free Cloudflare account | For a hostname like `mcp.yourdomain.com` you normally need **your own domain** managed by Cloudflare — the domain itself is paid (registrar) |

Notes:
- Everything else in this demo is free too: Floci, Valkey and Ollama run in Docker on your PC. Only mode B (real
  Bedrock) has a cost, per request.
- **SSE limitation:** this project's MCP server is **stateless** and answers each JSON-RPC request with a normal HTTP
  response, which is what quick tunnels support. If a client insists on an SSE stream and fails through the quick
  tunnel, use a named tunnel or another tunnel provider.
- Your PC must stay on and both terminals running; when you stop `cloudflared`, the URL stops working.

Sources: [TryCloudflare (quick tunnels)](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/do-more-with-tunnels/trycloudflare/) ·
[Cloudflare Zero Trust plans](https://www.cloudflare.com/plans/zero-trust-services/) ·
[cloudflared downloads](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/downloads/).

## 8. Safety checklist

- [ ] `CREATE_ORDER_ENABLED=false` (read-only).
- [ ] Share the URL privately (it has **no authentication**; anyone who has it can call the tools).
- [ ] Only sample/public data behind the tunnel — never a real customer database.
- [ ] Stop the tunnel (`Ctrl+C`) when the demo ends; the next run gets a new URL.
- [ ] For anything beyond a demo, use the deployment options and OAuth described in the [README](../../README.md#7-let-other-people-claude-accounts-and-apps-use-it).

## 9. Troubleshooting

| Symptom | Fix |
|---|---|
| `cloudflared` not found | Open a new terminal after installing; on Windows check the install folder is in `PATH` |
| Quick tunnel refuses to start | Remove/rename `config.yaml` in your `.cloudflared` folder (quick tunnels don't run when it exists) |
| Tunnel URL returns 502/1033 | The app is not running on `:8080`; check the first terminal |
| Claude says it cannot connect | Use the full URL ending in `/mcp`; check `tools/list` with curl through the tunnel |
| HTTP 429 | Quick-tunnel request limit reached; wait or use a named tunnel |
| `create_order` returns "disabled" | Expected in a read-only demo |
| Chat is slow | Ollama on CPU is slow; the MCP path (Claude on the other side) is not affected |
