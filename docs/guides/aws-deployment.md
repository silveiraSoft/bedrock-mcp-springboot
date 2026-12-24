# Deploying to AWS — free plan (single task) and AgentCore Gateway (paid plan)

> 🇪🇸 [Versión en español](aws-deployment.es.md) · Back to the [README](../../README.md)

The same build (`app.jar` / image `bedrock-mcp-springboot:<version>`) runs locally or on AWS. **Only the Spring profile
and environment variables change** — no code changes.

| Where | Profile | Identity | AI | MCP access |
|---|---|---|---|---|
| Your PC | `local` / `local,local-offline` | none (security off) | Bedrock via SSO, or Ollama | `http://localhost:8080/mcp` (+ tunnel for demos) |
| **AWS, low cost (free plan)** | **`aws`** | Cognito JWT | Bedrock + Guardrails | `https://<your-host>/mcp` with a Bearer token |
| **AWS + AgentCore Gateway (paid plan)** | `aws` (or `qa`/`prod`) | Cognito JWT; `/mcp` only for the gateway's scope | Bedrock + Guardrails | `https://<gateway>/mcp` (AgentCore handles OAuth for MCP clients) |
| AWS, full target architecture | `qa` / `prod` | Cognito + API Gateway + WAF | Bedrock via VPC endpoints | AgentCore Gateway (ADR-0009) |

> **Amazon Bedrock AgentCore is a paid-plan service** (not available on the AWS free plan). Path B below is ready to use
> when you upgrade; path A works with free-plan credits. Always create an **AWS Budgets** alarm first.

---

## 1. Configuration reference (profile `aws`)

| Variable | Required | Example | Purpose |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | ✅ | `aws` | Selects [`application-aws.yml`](../../src/main/resources/application-aws.yml) |
| `AWS_REGION` | ✅ | `us-east-1` | Region for Bedrock and Guardrails |
| `JWT_ISSUER_URI` | ✅ | `https://cognito-idp.us-east-1.amazonaws.com/us-east-1_AbCdEf123` | Token issuer (Cognito user pool) |
| `GUARDRAIL_ID` / `GUARDRAIL_VERSION` | ✅ | `abc123xyz` / `1` | Bedrock guardrail ([runbook](../runbooks/guardrail-setup.md)) |
| `BEDROCK_MODEL_ID` | — | `us.anthropic.claude-haiku-4-5-20251001-v1:0` | Model / inference profile |
| `MCP_REQUIRED_SCOPE` | — | `bedrock-mcp/tools.read` | Scope required on `/mcp` (recommended; mandatory with AgentCore) |
| `MCP_RESOURCE_URL` | — | `https://mcp.example.com/mcp` | Public MCP URL; enables OAuth discovery (RFC 9728) — not needed behind AgentCore |
| `MCP_AUTHORIZATION_SERVERS` | — | `https://cognito-idp.us-east-1.amazonaws.com/us-east-1_AbCdEf123` | Authorization server(s) announced to MCP clients |
| `CREATE_ORDER_ENABLED` | — | `false` (default in `aws`) | Read-only tools |
| `API_DOCS_ENABLED` | — | `true` | Swagger UI at `/swagger-ui.html` |
| `GUARDRAIL_MODE` | — | `BEDROCK` | `LOCAL` only to save cost in a throwaway test |

What the profile does: JWT validation on, Bedrock Guardrails, **in-memory cache (no ElastiCache)**, ECS-friendly JSON
logs, credentials from the **task role** (no keys), write tool off.

How the security settings behave (already covered by tests):

| Request | Result |
|---|---|
| `/actuator/health`, `/swagger-ui.html`, `/v3/api-docs`, `/.well-known/oauth-protected-resource/**` | Public |
| `/api/**` without a valid JWT | `401` |
| `/mcp` without a token | `401` + `WWW-Authenticate: Bearer resource_metadata="<MCP_RESOURCE_URL origin>/.well-known/oauth-protected-resource/mcp"` (when `MCP_RESOURCE_URL` is set) |
| `/mcp` with a valid JWT but without `MCP_REQUIRED_SCOPE` | `403` |
| `/mcp` with a valid JWT that has the scope | MCP response |

---

## 2. Path A — low cost, works on the free plan

```mermaid
flowchart LR
  C["MCP client / app<br/>(Bearer token)"] -->|HTTPS| E["HTTPS entry<br/>(ALB+ACM or Cloudflare Tunnel)"]
  E --> T["ECS Fargate task (ARM64)<br/>profile aws"]
  T --> B["Amazon Bedrock<br/>Claude + Guardrails"]
  C -. token .-> CG["Amazon Cognito<br/>user pool"]
  T -. JWKS .-> CG
```

### A1. Bedrock and Guardrails
1. In the Bedrock console (your region), make sure the account can invoke **Claude Haiku 4.5**. The first use of
   Anthropic models may ask for use-case details.
2. Create the guardrail and publish a **numbered version** — [runbook](../runbooks/guardrail-setup.md).

### A2. Cognito (identity)
1. Create a **user pool** (and a domain for the hosted endpoints).
2. Create a **resource server**: identifier `bedrock-mcp`, scope `tools.read` → full scope `bedrock-mcp/tools.read`.
3. Create the app clients you need:
   - **Machine-to-machine** (client credentials, with secret, scope `bedrock-mcp/tools.read`): for other backends and
     for AgentCore Gateway (path B).
   - **User-facing** (authorization code + PKCE): for your frontends calling `/api/v1/chat`.
4. Issuer: `https://cognito-idp.<region>.amazonaws.com/<userPoolId>` → `JWT_ISSUER_URI`.

### A3. Image in Amazon ECR
```bash
aws ecr create-repository --repository-name bedrock-mcp-springboot
aws ecr get-login-password | docker login --username AWS --password-stdin <account>.dkr.ecr.<region>.amazonaws.com
docker buildx build --platform linux/arm64 -t <account>.dkr.ecr.<region>.amazonaws.com/bedrock-mcp-springboot:0.1.0 --push .
```
(Never commit the account id; keep it in your shell or CI variables.)

### A4. ECS Fargate (one task)
- Cluster + task definition: **ARM64**, 0.5 vCPU / 1 GB to start, port 8080, environment variables from section 1,
  health check `GET /actuator/health/readiness`, logs to CloudWatch.
- **Task role** with least privilege: `bedrock:InvokeModel` and `bedrock:InvokeModelWithResponseStream` on the model /
  inference-profile ARNs, `bedrock:ApplyGuardrail` on the guardrail ARN. **Execution role**: pull from ECR, write logs.
- Service: desired count **1**, public subnet with public IP (no NAT gateway), security group open only to your HTTPS
  entry point.

### A5. HTTPS entry point (MCP clients require HTTPS)
| Option | Cost | Notes |
|---|---|---|
| Application Load Balancer + ACM certificate | ~USD 18+/month + domain | Stable `https://mcp.yourdomain.com`; standard AWS setup |
| **cloudflared sidecar** in the same task | Free (quick tunnel) | `cloudflared tunnel --url http://localhost:8080`; URL changes on every restart. A named tunnel (free Cloudflare account) gives a stable hostname but needs your own domain |

### A6. Test it
```bash
# 1) token (machine-to-machine)
TOKEN=$(curl -s -u "$CLIENT_ID:$CLIENT_SECRET" \
  -d "grant_type=client_credentials&scope=bedrock-mcp/tools.read" \
  https://<cognito-domain>.auth.<region>.amazoncognito.com/oauth2/token | jq -r .access_token)

# 2) MCP
curl -s https://<your-host>/mcp -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'

# 3) Claude Code with the token
claude mcp add --transport http bedrock-aws https://<your-host>/mcp --header "Authorization: Bearer $TOKEN"
```

### A7. Claude.ai custom connectors on path A
Claude connectors sign the **user** in with OAuth and register themselves with **Dynamic Client Registration (DCR)** or
a **Client ID Metadata Document (CIMD)**; they do not use client credentials
([docs](https://claude.com/docs/connectors/building/authentication)). Set `MCP_RESOURCE_URL` and
`MCP_AUTHORIZATION_SERVERS` so the app announces its authorization server, and use an authorization server that supports
DCR or CIMD. Cognito user pools do not offer DCR out of the box; check CIMD support for your setup or use an identity
provider with DCR. Until then, use Claude Code with a header token (A6) or path B.

---

## 3. Path B — AgentCore Gateway (paid plan)

```mermaid
flowchart LR
  C["MCP clients<br/>(Claude, agents)"] -->|"HTTPS · user/agent JWT"| G["Bedrock AgentCore Gateway<br/>inbound: CUSTOM_JWT (Cognito)<br/>RFC 9728 metadata · tool policies"]
  G -->|"OAuth client credentials<br/>scope bedrock-mcp/tools.read"| T["Spring Boot /mcp<br/>profile aws · MCP_REQUIRED_SCOPE"]
  T --> B["Amazon Bedrock"]
  G -. "optional private endpoint<br/>(VPC Lattice)" .-> T
```

The gateway becomes the **only public MCP entry**; the app accepts `/mcp` calls only with the gateway's scope.

### B1. App settings
```
SPRING_PROFILES_ACTIVE=aws
MCP_REQUIRED_SCOPE=bedrock-mcp/tools.read     # only tokens with this scope may call /mcp
# MCP_RESOURCE_URL not needed: the gateway publishes the discovery metadata to clients
```

### B2. Outbound: how the gateway calls your MCP server
1. Create an **OAuth2 credential provider** in AgentCore Identity with the Cognito discovery URL
   (`<JWT_ISSUER_URI>/.well-known/openid-configuration`) and the **machine-to-machine** client id/secret (A2).
2. Create a gateway **target of type MCP server**:
   - endpoint: `https://<your-host>/mcp`, or a **private endpoint** (managed VPC Lattice resource) to reach an internal
     ALB/task without exposing it to the internet;
   - outbound auth: the OAuth credential provider, scopes `["bedrock-mcp/tools.read"]`.
3. The gateway calls `tools/list` when the target is created. Run **SynchronizeGatewayTargets** whenever the tools
   change.

### B3. Inbound: who can call the gateway
- Authorizer **CUSTOM_JWT** with the Cognito discovery URL and the allowed clients/audiences.
- The gateway answers `401` with `WWW-Authenticate … resource_metadata` pointing to its
  `/.well-known/oauth-protected-resource` (RFC 9728), which MCP clients use to find the authorization server.
- For Claude.ai custom connectors the authorization server must support DCR or CIMD (see A7).

### B4. Compatibility notes
- AgentCore Gateway MCP targets support protocol versions 2025-03-26, 2025-06-18, 2025-11-25 and 2026-07-28; this
  server is stateless (Streamable HTTP).
- Alternative without the MCP server: an **OpenAPI target** using [`docs/api/openapi.yaml`](../api/openapi.yaml) turns
  the REST API into tools directly (no custom tool descriptions or tool-level guardrails).

Sources: [MCP server targets](https://docs.aws.amazon.com/bedrock-agentcore/latest/devguide/gateway-target-MCPservers.html) ·
[Outbound authorization](https://docs.aws.amazon.com/bedrock-agentcore/latest/devguide/gateway-outbound-auth.html) ·
[Inbound authorization](https://docs.aws.amazon.com/bedrock-agentcore/latest/devguide/gateway-inbound-auth.html) ·
[VPC egress](https://docs.aws.amazon.com/bedrock-agentcore/latest/devguide/gateway-vpc-egress.html).

---

## 4. Cost control and cleanup
- Create an **AWS Budgets** alarm before deploying; on the free plan, check remaining credits in *Billing → Free Tier*.
- Path A main costs: Fargate task (~USD 10–20/month for 0.5 vCPU ARM64 always on), Bedrock tokens, CloudWatch logs;
  ALB if you choose it.
- Stop when not in use: set the ECS service desired count to `0`.
- Cleanup: delete the ECS service/cluster, ECR images, log groups, Cognito user pool, guardrail and (path B) the gateway
  and its targets.

Infrastructure as code (Terraform) and CI/CD are the next milestone; this guide is the manual equivalent.
