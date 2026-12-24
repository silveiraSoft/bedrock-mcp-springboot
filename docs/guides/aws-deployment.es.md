# Desplegar en AWS — plan gratuito (una tarea) y AgentCore Gateway (plan de pago)

> 🇬🇧 [English version](aws-deployment.md) · Volver al [README](../../README.es.md)

El mismo build (`app.jar` / imagen `bedrock-mcp-springboot:<versión>`) corre en local o en AWS. **Solo cambian el perfil
de Spring y las variables de entorno** — sin cambiar código.

| Dónde | Perfil | Identidad | IA | Acceso MCP |
|---|---|---|---|---|
| Tu PC | `local` / `local,local-offline` | ninguna (seguridad apagada) | Bedrock vía SSO, u Ollama | `http://localhost:8080/mcp` (+ túnel para demos) |
| **AWS, bajo costo (plan gratuito)** | **`aws`** | JWT de Cognito | Bedrock + Guardrails | `https://<tu-host>/mcp` con token Bearer |
| **AWS + AgentCore Gateway (plan de pago)** | `aws` (o `qa`/`prod`) | JWT de Cognito; `/mcp` solo con el scope del gateway | Bedrock + Guardrails | `https://<gateway>/mcp` (AgentCore gestiona el OAuth de los clientes MCP) |
| AWS, arquitectura objetivo completa | `qa` / `prod` | Cognito + API Gateway + WAF | Bedrock vía endpoints de VPC | AgentCore Gateway (ADR-0009) |

> **Amazon Bedrock AgentCore es un servicio del plan de pago** (no está disponible en el plan gratuito de AWS). El
> camino B queda listo para cuando cambies de plan; el camino A funciona con los créditos del plan gratuito. Crea
> siempre primero una alarma de **AWS Budgets**.

---

## 1. Referencia de configuración (perfil `aws`)

| Variable | Obligatoria | Ejemplo | Para qué |
|---|---|---|---|
| `SPRING_PROFILES_ACTIVE` | ✅ | `aws` | Activa [`application-aws.yml`](../../src/main/resources/application-aws.yml) |
| `AWS_REGION` | ✅ | `us-east-1` | Región de Bedrock y Guardrails |
| `JWT_ISSUER_URI` | ✅ | `https://cognito-idp.us-east-1.amazonaws.com/us-east-1_AbCdEf123` | Emisor de los tokens (user pool de Cognito) |
| `GUARDRAIL_ID` / `GUARDRAIL_VERSION` | ✅ | `abc123xyz` / `1` | Guardrail de Bedrock ([guía](../runbooks/guardrail-setup.md)) |
| `BEDROCK_MODEL_ID` | — | `us.anthropic.claude-haiku-4-5-20251001-v1:0` | Modelo / perfil de inferencia |
| `MCP_REQUIRED_SCOPE` | — | `bedrock-mcp/tools.read` | Scope exigido en `/mcp` (recomendado; obligatorio con AgentCore) |
| `MCP_RESOURCE_URL` | — | `https://mcp.ejemplo.com/mcp` | URL pública del MCP; activa el descubrimiento OAuth (RFC 9728) — no hace falta detrás de AgentCore |
| `MCP_AUTHORIZATION_SERVERS` | — | `https://cognito-idp.us-east-1.amazonaws.com/us-east-1_AbCdEf123` | Servidor(es) de autorización que se anuncian a los clientes MCP |
| `CREATE_ORDER_ENABLED` | — | `false` (por defecto en `aws`) | Herramientas de solo lectura |
| `API_DOCS_ENABLED` | — | `true` | Swagger UI en `/swagger-ui.html` |
| `GUARDRAIL_MODE` | — | `BEDROCK` | `LOCAL` solo para ahorrar en una prueba desechable |

Qué hace el perfil: valida JWT, usa Bedrock Guardrails, **caché en memoria (sin ElastiCache)**, logs JSON para ECS,
credenciales del **rol de la tarea** (sin claves) y herramienta de escritura apagada.

Cómo se comporta la seguridad (cubierto por pruebas):

| Petición | Resultado |
|---|---|
| `/actuator/health`, `/swagger-ui.html`, `/v3/api-docs`, `/.well-known/oauth-protected-resource/**` | Públicas |
| `/api/**` sin un JWT válido | `401` |
| `/mcp` sin token | `401` + `WWW-Authenticate: Bearer resource_metadata="<origen de MCP_RESOURCE_URL>/.well-known/oauth-protected-resource/mcp"` (si `MCP_RESOURCE_URL` está definido) |
| `/mcp` con JWT válido pero sin `MCP_REQUIRED_SCOPE` | `403` |
| `/mcp` con JWT válido que incluye el scope | Respuesta MCP |

---

## 2. Camino A — bajo costo, funciona en el plan gratuito

```mermaid
flowchart LR
  C["Cliente MCP / app<br/>(token Bearer)"] -->|HTTPS| E["Entrada HTTPS<br/>(ALB+ACM o Cloudflare Tunnel)"]
  E --> T["Tarea ECS Fargate (ARM64)<br/>perfil aws"]
  T --> B["Amazon Bedrock<br/>Claude + Guardrails"]
  C -. token .-> CG["Amazon Cognito<br/>user pool"]
  T -. JWKS .-> CG
```

### A1. Bedrock y Guardrails
1. En la consola de Bedrock (tu región), comprueba que la cuenta puede invocar **Claude Haiku 4.5**. El primer uso de
   modelos de Anthropic puede pedir datos del caso de uso.
2. Crea el guardrail y publica una **versión numerada** — [guía](../runbooks/guardrail-setup.md).

### A2. Cognito (identidad)
1. Crea un **user pool** (y un dominio para los endpoints alojados).
2. Crea un **resource server**: identificador `bedrock-mcp`, scope `tools.read` → scope completo `bedrock-mcp/tools.read`.
3. Crea los app clients que necesites:
   - **Máquina a máquina** (client credentials, con secreto, scope `bedrock-mcp/tools.read`): para otros backends y
     para AgentCore Gateway (camino B).
   - **De usuario** (authorization code + PKCE): para tus frontends que llaman a `/api/v1/chat`.
4. Emisor: `https://cognito-idp.<región>.amazonaws.com/<userPoolId>` → `JWT_ISSUER_URI`.

### A3. Imagen en Amazon ECR
```bash
aws ecr create-repository --repository-name bedrock-mcp-springboot
aws ecr get-login-password | docker login --username AWS --password-stdin <cuenta>.dkr.ecr.<región>.amazonaws.com
docker buildx build --platform linux/arm64 -t <cuenta>.dkr.ecr.<región>.amazonaws.com/bedrock-mcp-springboot:0.1.0 --push .
```
(Nunca subas el id de cuenta al repo; déjalo en tu terminal o en variables del CI.)

### A4. ECS Fargate (una tarea)
- Cluster + task definition: **ARM64**, 0.5 vCPU / 1 GB para empezar, puerto 8080, variables de la sección 1, health
  check `GET /actuator/health/readiness`, logs a CloudWatch.
- **Rol de la tarea** con mínimo privilegio: `bedrock:InvokeModel` y `bedrock:InvokeModelWithResponseStream` sobre los
  ARN del modelo / perfil de inferencia, `bedrock:ApplyGuardrail` sobre el ARN del guardrail. **Rol de ejecución**:
  descargar de ECR y escribir logs.
- Servicio: **1** tarea, subred pública con IP pública (sin NAT gateway), security group abierto solo a tu entrada
  HTTPS.

### A5. Entrada HTTPS (los clientes MCP exigen HTTPS)
| Opción | Costo | Notas |
|---|---|---|
| Application Load Balancer + certificado ACM | ~USD 18+/mes + dominio | `https://mcp.tudominio.com` estable; configuración estándar de AWS |
| **Contenedor cloudflared** en la misma tarea | Gratis (túnel rápido) | `cloudflared tunnel --url http://localhost:8080`; la URL cambia en cada reinicio. Un túnel con nombre (cuenta gratuita de Cloudflare) da un nombre fijo pero requiere dominio propio |

### A6. Probarlo
```bash
# 1) token (máquina a máquina)
TOKEN=$(curl -s -u "$CLIENT_ID:$CLIENT_SECRET" \
  -d "grant_type=client_credentials&scope=bedrock-mcp/tools.read" \
  https://<dominio-cognito>.auth.<región>.amazoncognito.com/oauth2/token | jq -r .access_token)

# 2) MCP
curl -s https://<tu-host>/mcp -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'

# 3) Claude Code con el token
claude mcp add --transport http bedrock-aws https://<tu-host>/mcp --header "Authorization: Bearer $TOKEN"
```

### A7. Conectores personalizados de Claude.ai en el camino A
Los conectores de Claude hacen que el **usuario** inicie sesión con OAuth y se registran mediante **Dynamic Client
Registration (DCR)** o un **Client ID Metadata Document (CIMD)**; no usan client credentials
([docs](https://claude.com/docs/connectors/building/authentication)). Define `MCP_RESOURCE_URL` y
`MCP_AUTHORIZATION_SERVERS` para que la app anuncie su servidor de autorización, y usa uno que soporte DCR o CIMD. Los
user pools de Cognito no ofrecen DCR de serie; revisa el soporte de CIMD en tu configuración o usa un proveedor de
identidad con DCR. Mientras tanto, usa Claude Code con un token en la cabecera (A6) o el camino B.

---

## 3. Camino B — AgentCore Gateway (plan de pago)

```mermaid
flowchart LR
  C["Clientes MCP<br/>(Claude, agentes)"] -->|"HTTPS · JWT de usuario/agente"| G["Bedrock AgentCore Gateway<br/>entrada: CUSTOM_JWT (Cognito)<br/>metadatos RFC 9728 · políticas por herramienta"]
  G -->|"OAuth client credentials<br/>scope bedrock-mcp/tools.read"| T["Spring Boot /mcp<br/>perfil aws · MCP_REQUIRED_SCOPE"]
  T --> B["Amazon Bedrock"]
  G -. "endpoint privado opcional<br/>(VPC Lattice)" .-> T
```

El gateway pasa a ser la **única entrada MCP pública**; la app solo acepta llamadas a `/mcp` con el scope del gateway.

### B1. Configuración de la app
```
SPRING_PROFILES_ACTIVE=aws
MCP_REQUIRED_SCOPE=bedrock-mcp/tools.read     # solo tokens con este scope pueden llamar a /mcp
# MCP_RESOURCE_URL no hace falta: el gateway publica los metadatos de descubrimiento a los clientes
```

### B2. Salida: cómo llama el gateway a tu servidor MCP
1. Crea un **OAuth2 credential provider** en AgentCore Identity con la URL de descubrimiento de Cognito
   (`<JWT_ISSUER_URI>/.well-known/openid-configuration`) y el client id/secret **máquina a máquina** (A2).
2. Crea un **target del gateway de tipo MCP server**:
   - endpoint: `https://<tu-host>/mcp`, o un **endpoint privado** (recurso VPC Lattice gestionado) para llegar a un ALB
     interno o a la tarea sin exponerla a internet;
   - autenticación de salida: el OAuth credential provider, scopes `["bedrock-mcp/tools.read"]`.
3. El gateway llama a `tools/list` al crear el target. Ejecuta **SynchronizeGatewayTargets** cada vez que cambien las
   herramientas.

### B3. Entrada: quién puede llamar al gateway
- Autorizador **CUSTOM_JWT** con la URL de descubrimiento de Cognito y los clientes/audiencias permitidos.
- El gateway responde `401` con `WWW-Authenticate … resource_metadata` apuntando a su
  `/.well-known/oauth-protected-resource` (RFC 9728), que los clientes MCP usan para encontrar el servidor de
  autorización.
- Para conectores personalizados de Claude.ai, el servidor de autorización debe soportar DCR o CIMD (ver A7).

### B4. Notas de compatibilidad
- Los targets MCP de AgentCore Gateway soportan las versiones de protocolo 2025-03-26, 2025-06-18, 2025-11-25 y
  2026-07-28; este servidor es sin estado (Streamable HTTP).
- Alternativa sin el servidor MCP: un **target OpenAPI** con [`docs/api/openapi.yaml`](../api/openapi.yaml) convierte la
  API REST directamente en herramientas (sin descripciones propias ni guardrails por herramienta).

Fuentes: [Targets MCP server](https://docs.aws.amazon.com/bedrock-agentcore/latest/devguide/gateway-target-MCPservers.html) ·
[Autorización de salida](https://docs.aws.amazon.com/bedrock-agentcore/latest/devguide/gateway-outbound-auth.html) ·
[Autorización de entrada](https://docs.aws.amazon.com/bedrock-agentcore/latest/devguide/gateway-inbound-auth.html) ·
[Salida a VPC](https://docs.aws.amazon.com/bedrock-agentcore/latest/devguide/gateway-vpc-egress.html).

---

## 4. Control de costos y limpieza
- Crea una alarma de **AWS Budgets** antes de desplegar; en el plan gratuito revisa los créditos restantes en
  *Billing → Free Tier*.
- Costos principales del camino A: tarea Fargate (~USD 10–20/mes con 0.5 vCPU ARM64 siempre encendida), tokens de
  Bedrock, logs de CloudWatch; el ALB si lo eliges.
- Apágalo cuando no lo uses: pon el número deseado de tareas del servicio ECS en `0`.
- Limpieza: borra el servicio/cluster ECS, imágenes de ECR, grupos de logs, user pool de Cognito, el guardrail y (camino
  B) el gateway y sus targets.

La infraestructura como código (Terraform) y el CI/CD son el siguiente hito; esta guía es el equivalente manual.
