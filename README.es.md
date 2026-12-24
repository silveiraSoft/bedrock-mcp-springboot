# bedrock-mcp-springboot

> 🇬🇧 [English version](README.md)

**Habla con tu API REST en lenguaje natural.** Este proyecto pone una puerta de entrada en lenguaje natural **y** un
servidor [Model Context Protocol (MCP)](https://modelcontextprotocol.io) delante de una API REST hecha con Spring Boot.
La IA es **Amazon Bedrock** (Claude, API Converse con uso de herramientas), protegida por **Amazon Bedrock Guardrails**.

`Java 25 · Spring Boot 4.1.2 · Spring AI 2.0.2 · AWS SDK 2.55.14 · springdoc-openapi 3 · Maven · Docker · Floci · Valkey`

| 📘 Documentación de la API | Dónde |
|---|---|
| Swagger UI (página pública) | <https://silveirasoft.github.io/bedrock-mcp-springboot/api/> ¹ |
| Abrir el contrato en Swagger Editor | [editor.swagger.io ↗](https://editor.swagger.io/?url=https://raw.githubusercontent.com/silveiraSoft/bedrock-mcp-springboot/main/docs/api/openapi.yaml) |
| Documentación en vivo desde el código (app en ejecución) | `http://localhost:8080/swagger-ui.html` · JSON `http://localhost:8080/v3/api-docs` |
| Archivo del contrato | [`docs/api/openapi.yaml`](docs/api/openapi.yaml) |

¹ Disponible cuando se active GitHub Pages para la carpeta `docs/` (ver [Documentación de la API](#5-documentación-de-la-api-swagger--openapi)).

> **Estado — prototipo v0.1.0.** El código, la arquitectura y las decisiones están completos, pero el build y el flujo
> de punta a punta **todavía no se han verificado** (falta el primer build verde) y no hay nada desplegado. Úsalo como
> implementación de referencia hasta que las pruebas pasen en CI.

## 🚀 Empieza aquí — guías

| Quiero… | Guía |
|---|---|
| **Ejecutarlo en local, publicarlo con Cloudflare y que alguien use el MCP desde Claude, otro cliente de IA o su propia app** — qué debe configurar cada cliente y qué datos necesita | **[Guía de inicio y conexión al MCP](docs/guides/mcp-connection-guide.md)** (en inglés) |
| Una demo rápida para otra persona desde mi PC (paso a paso, con costos y seguridad) | [Demo local: Floci + Cloudflare Tunnel](docs/guides/local-demo.es.md) ([EN](docs/guides/local-demo.md)) |
| Ejecutarlo en AWS (camino de bajo costo con el plan gratuito, o AgentCore Gateway con plan de pago) | [Despliegue en AWS](docs/guides/aws-deployment.es.md) ([EN](docs/guides/aws-deployment.md)) |
| Ver la API | [Swagger / OpenAPI](#5-documentación-de-la-api-swagger--openapi) |
| Entender las decisiones de diseño | [Por qué esta arquitectura](#9-por-qué-esta-arquitectura) · [ADRs](docs/adr) |

---

## Contenido
1. [Qué es y para qué sirve](#1-qué-es-y-para-qué-sirve)
2. [Cómo funciona](#2-cómo-funciona)
3. [Qué incluye](#3-qué-incluye)
4. [Instalar y ejecutar](#4-instalar-y-ejecutar)
5. [Documentación de la API (Swagger / OpenAPI)](#5-documentación-de-la-api-swagger--openapi)
6. [Usar el servidor MCP](#6-usar-el-servidor-mcp)
7. [Que otras personas, cuentas de Claude y aplicaciones lo usen](#7-que-otras-personas-cuentas-de-claude-y-aplicaciones-lo-usen)
8. [Desplegarlo](#8-desplegarlo)
9. [Por qué esta arquitectura](#9-por-qué-esta-arquitectura) — incluye [por qué Bedrock](#91-por-qué-amazon-bedrock) y [Floci frente a una cuenta real de AWS](#92-por-qué-floci-y-cuándo-usar-una-cuenta-real-de-aws)
10. [Cuándo usarlo (y cuándo no)](#10-cuándo-usarlo-y-cuándo-no)
11. [Comparación con otros lenguajes y formas de implementar MCP](#11-comparación-con-otros-lenguajes-y-formas-de-implementar-mcp)
12. [Configuración, perfiles e identidad en AWS](#12-configuración-perfiles-e-identidad-en-aws)
13. [Pruebas, estructura y seguridad](#13-pruebas-estructura-y-seguridad)

---

## 1. Qué es y para qué sirve

La mayoría de las empresas ya tienen APIs REST. Cada vez más, usuarios y agentes de IA quieren usarlas **preguntando**,
no llenando formularios ni leyendo referencias técnicas: *"¿Tienen una carpa para 2 personas por menos de 400 dólares?
¿Hay en stock?"*

Este proyecto muestra una forma lista para producción de lograrlo **sin reescribir la API**:

- **Para tus propios frontends (web, móvil, socios):** `POST /api/v1/chat` recibe una frase; el modelo decide qué
  operaciones de la API llamar (herramientas), el servicio las ejecuta y responde en español o inglés. El frontend no
  necesita saber nada de IA.
- **Para agentes y asistentes de IA (Claude, ChatGPT, IDEs, otros agentes):** `POST /mcp` publica esas mismas
  operaciones como herramientas MCP. El cliente usa su propio modelo y llama a tu API con el protocolo estándar.
- **Seguridad primero:** cada pregunta y respuesta del chat pasa por Bedrock Guardrails (inyección de prompts,
  enmascarado de datos personales, temas prohibidos), las herramientas son acotadas y validadas, y en QA/PROD cada
  llamada exige un JWT.

La API de catálogo de este repo (productos y pedidos) es un **ejemplo**. Sustitúyela por tu API: el patrón se mantiene.

## 2. Cómo funciona

```mermaid
flowchart LR
  U["Usuario / frontend<br/>'¿carpas por menos de $400?'"] -->|POST /api/v1/chat| C
  A["Cliente de IA<br/>(Claude, ChatGPT, IDE)"] -->|POST /mcp · tools/call| M
  subgraph APP["Servicio Spring Boot (un solo desplegable)"]
    C["Servicio de chat"] --> G1["Guardrail ENTRADA"] --> L["Claude en Bedrock<br/>(Converse + herramientas)"]
    L -->|llamada a herramienta| T["Herramientas<br/>search_products · get_product · create_order"]
    M["Servidor MCP<br/>(Streamable HTTP, sin estado)"] --> T
    T --> R["API REST<br/>/api/v1/products · /orders"]
    L --> G2["Guardrail SALIDA"] --> C
  end
  T -. caché .-> V[("Valkey")]
```

1. **Ruta de chat:** guardrail sobre la entrada → el modelo elige herramientas → cada herramienta llama a la API REST
   (con el token del usuario) → guardrail sobre la salida → respuesta JSON estable (`answer`, `guardrail`, `usage`,
   `conversationId`).
2. **Ruta MCP:** el cliente de IA externo hace el razonamiento; el servicio solo expone las herramientas. Esta ruta no
   genera costo de Bedrock.

Arquitectura objetivo completa (API Gateway, WAF, Cognito, ECS Fargate, AgentCore Gateway, endpoints de VPC) con
diagramas: [`docs/architecture/architecture.md`](docs/architecture/architecture.md) ·
[draw.io](docs/architecture/architecture.drawio).

![Arquitectura AWS](docs/architecture/architecture-aws.png)

## 3. Qué incluye

| Endpoint | Propósito |
|---|---|
| `POST /api/v1/chat` | Lenguaje natural → Guardrail (entrada) → Claude en Bedrock → herramientas → API REST → Guardrail (salida) |
| `POST /mcp` | Servidor MCP (Streamable HTTP, sin estado) con las herramientas `search_products`, `get_product`, `create_order` |
| `GET /api/v1/products`, `GET /api/v1/products/{id}`, `POST /api/v1/orders` | API REST de negocio de ejemplo (sustitúyela por la tuya) |
| `GET /swagger-ui.html`, `GET /v3/api-docs` | Swagger UI y OpenAPI generados desde el código (desactivados en PROD) |
| `GET /actuator/health/{liveness,readiness}` | Sondas de salud para ECS/ALB |

> ⚠️ `create_order` tiene efectos (crea pedidos). La release 1 está planeada como **solo lectura**: define
> `CREATE_ORDER_ENABLED=false` (propiedad `app.tools.create-order-enabled`) antes de exponer el MCP a otras personas —
> así la herramienta se niega a crear pedidos.

## 4. Instalar y ejecutar

### 4.1 Requisitos
| Herramienta | Para qué | Comprobar |
|---|---|---|
| **JDK 25** (Temurin, Corretto…) | compilar y ejecutar | `java -version` |
| **Docker Desktop** (Compose v2) | Floci (emulador de AWS) y Valkey (caché) | `docker compose version` |
| **Git** (Windows: Git for Windows) | clonar | `git --version` |
| *Opcional* **AWS CLI v2** + acceso por IAM Identity Center a una cuenta con acceso a modelos de Bedrock | IA y guardrails reales | `aws --version` |
| *Opcional* **Node.js 18+** | MCP Inspector (`npx`) | `node -v` |

**No** necesitas instalar Maven: el proyecto incluye el Maven Wrapper (`./mvnw`, en Windows `mvnw.cmd`).

### 4.2 Inicio rápido (5 minutos, sin cuenta de AWS)
> 👉 ¿Quieres que otra persona lo pruebe desde **su cuenta de Claude** mientras corre en tu PC? Sigue la
> **[guía paso a paso de la demo local con Floci + Cloudflare Tunnel](docs/guides/local-demo.es.md)** ([English](docs/guides/local-demo.md)).

```bash
git clone https://github.com/silveiraSoft/bedrock-mcp-springboot.git
cd bedrock-mcp-springboot

docker compose --profile offline up -d           # Floci :4566, Valkey :6379, Ollama :11434
docker exec ollama ollama pull qwen3:8b          # modelo local con herramientas (descarga ~5 GB)

# Linux/macOS
SPRING_PROFILES_ACTIVE=local,local-offline ./mvnw spring-boot:run
# Windows (cmd)
set SPRING_PROFILES_ACTIVE=local,local-offline && mvnw.cmd spring-boot:run
# Windows (PowerShell)
$env:SPRING_PROFILES_ACTIVE="local,local-offline"; .\mvnw.cmd spring-boot:run
```
Después:
```bash
curl http://localhost:8080/actuator/health
curl "http://localhost:8080/api/v1/products?category=camping"
curl -X POST http://localhost:8080/api/v1/chat -H "Content-Type: application/json" \
     -d '{"message":"¿Tienen una carpa para 2 personas por menos de 400 dólares?"}'
```
Abre **<http://localhost:8080/swagger-ui.html>** para explorar y probar la API, y
[`docs/api/requests.http`](docs/api/requests.http) (IntelliJ HTTP Client / VS Code REST Client) para llamadas listas,
incluidas pruebas de guardrails y de MCP.

### 4.3 Opción A — Bedrock real (recomendada para resultados reales)
```bash
docker compose up -d                              # Floci :4566 (+ siembra el secreto) y Valkey :6379
aws configure sso --profile bedrock-dev           # una vez — IAM Identity Center, sin access keys
aws sso login --profile bedrock-dev
AWS_PROFILE=bedrock-dev ./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```
IntelliJ: *File → Open → pom.xml (as project)*, ejecuta `BedrockMcpApplication` con el perfil activo `local` y la
variable `AWS_PROFILE=bedrock-dev` (opcional `GUARDRAIL_MODE=BEDROCK;GUARDRAIL_ID=<id>`).
Guías: [configurar AWS SSO](docs/runbooks/aws-sso-setup.md) · [crear el guardrail](docs/runbooks/guardrail-setup.md).

### 4.4 Opción B — todo en contenedores
```bash
cp .env.example .env                              # define AWS_PROFILE (y AWS_DIR en Windows)
./scripts/docker-build.sh                         # -> imagen bedrock-mcp-springboot:0.1.0 (PowerShell: .\scripts\docker-build.ps1)
docker compose --profile app up -d                # nombre del contenedor: bedrock-mcp-springboot
```

### 4.5 Opción C — stub de Bedrock en Floci (pruebas de cableado en CI)
`SPRING_PROFILES_ACTIVE=local,floci-bedrock` — las llamadas a Bedrock van a Floci (respuesta fija, sin herramientas).
Con `FLOCI_BEDROCK_BACKEND=proxy` reenvía Converse a la API compatible con OpenAI de Ollama.

### 4.6 Problemas comunes
| Síntoma | Solución |
|---|---|
| `UnsupportedClassVersionError` / el build falla por la versión de Java | Usa JDK 25 (`JAVA_HOME`) |
| Conexión rechazada a `localhost:6379` o `:4566` | `docker compose up -d` y espera a que los contenedores estén sanos |
| El chat responde con un error de AWS (502) | `aws sso login --profile bedrock-dev`; revisa el acceso al modelo en la consola de Bedrock y la región |
| El chat va lento sin AWS | Ollama en CPU es lento; usa un modelo más pequeño (`OLLAMA_MODEL`) o la opción A |
| Windows: `dubious ownership` en Git | `git config --global --add safe.directory <ruta>` |

## 5. Documentación de la API (Swagger / OpenAPI)

Hay **dos fuentes complementarias**:

| Fuente | Qué es | Mejor para |
|---|---|---|
| **Generada desde el código** (springdoc) | `GET /v3/api-docs` (JSON), `/v3/api-docs.yaml`, Swagger UI en `/swagger-ui.html` | Siempre coincide con el código en ejecución; *Try it out* contra tu instancia |
| **Archivo de contrato** [`docs/api/openapi.yaml`](docs/api/openapi.yaml) | Contrato OpenAPI 3 mantenido a mano, que incluye el **endpoint MCP** (JSON-RPC, no es un controlador REST) y ejemplos | Importar en API Gateway, destino OpenAPI de AgentCore Gateway, leer sin ejecutar nada |

Formas de verla:
1. **App en ejecución:** <http://localhost:8080/swagger-ui.html>. Activa en `local` y `qa`, desactivada en `prod`
   (`springdoc.*.enabled=false`).
2. **Swagger Editor, sin configurar nada:**
   [abrir el contrato ↗](https://editor.swagger.io/?url=https://raw.githubusercontent.com/silveiraSoft/bedrock-mcp-springboot/main/docs/api/openapi.yaml).
3. **Página pública (GitHub Pages):** [`docs/api/index.html`](docs/api/index.html) muestra el contrato con Swagger UI.
   Actívalo una vez: GitHub → *Settings → Pages → Build and deployment → Deploy from a branch → `main` / `/docs`*.
   Queda en <https://silveirasoft.github.io/bedrock-mcp-springboot/api/>.

Mantén ambas sincronizadas: cuando cambie un controlador, exporta el YAML generado
(`curl http://localhost:8080/v3/api-docs.yaml`) y concílialo con `docs/api/openapi.yaml` en el mismo pull request.

## 6. Usar el servidor MCP

> Recorrido completo para nuevos usuarios y aplicaciones: **[guía de inicio y conexión al MCP](docs/guides/mcp-connection-guide.md)** (en inglés).

El endpoint MCP es `POST /mcp` (Streamable HTTP, **sin estado**: cada petición es independiente, así que cualquier
instancia detrás de un balanceador puede responder). Herramientas: `search_products`, `get_product`, `create_order`.

### 6.1 Ver el resultado crudo de las herramientas — MCP Inspector
```bash
npx @modelcontextprotocol/inspector
```
Transport **Streamable HTTP**, URL `http://localhost:8080/mcp` → *Connect* → *Tools* → `search_products` → *Run*. Ves
exactamente el JSON que la API devuelve al cliente de IA.

### 6.2 Con curl (JSON-RPC)
```bash
curl -s http://localhost:8080/mcp -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" -H "MCP-Protocol-Version: 2025-06-18" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'

curl -s http://localhost:8080/mcp -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" -H "MCP-Protocol-Version: 2025-06-18" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"search_products","arguments":{"query":"tent"}}}'
```

### 6.3 En lenguaje natural desde Claude Code (misma máquina)
```bash
claude mcp add --transport http bedrock-mcp http://localhost:8080/mcp
claude    # y pregunta: "¿Qué productos de camping hay en stock y cuánto cuestan?"
```
Claude lee las descripciones de las herramientas, llama a `search_products`, recibe el JSON y responde en lenguaje
natural.

## 7. Que otras personas, cuentas de Claude y aplicaciones lo usen

Un servidor MCP se comparte por **URL**, no copiando archivos. Quien se conecte necesita: (1) una **URL HTTPS
alcanzable desde su cliente** y (2) **credenciales** si el servidor las exige.

| Quién quiere usarlo | Cómo | Requisitos |
|---|---|---|
| Tú, en tu máquina (Claude Code, Inspector, IDE) | `http://localhost:8080/mcp` | App ejecutándose localmente |
| **La cuenta de Claude de otra persona** (claude.ai web, Desktop, móvil) — paso a paso: [guía de la demo local](docs/guides/local-demo.es.md) | Agrega un **conector personalizado** con tu URL MCP (Claude → Settings/Customize → Connectors → *Add custom connector*) | **URL HTTPS pública** — Claude se conecta desde los servidores de Anthropic, así que `localhost` no sirve — y un modo de autenticación que Claude soporte (abajo) |
| Una organización Claude Team/Enterprise | Un owner agrega el conector una vez para toda la organización | Lo mismo |
| ChatGPT (modo desarrollador), Cursor, VS Code, Gemini CLI y otros clientes MCP | Agregan la misma URL en su configuración MCP | URL alcanzable desde ese cliente + autenticación |
| **Otra aplicación** que quiere consultar la API en lenguaje natural | Llama a `POST /api/v1/chat` (lo más simple) o usa un SDK cliente de MCP contra `/mcp` | Acceso de red + JWT (QA/PROD) |

### 7.1 Autenticación para los conectores de Claude
Los conectores personalizados de Claude soportan **sin autenticación (authless)** y **OAuth 2.0 con Dynamic Client
Registration o Client ID Metadata Documents** (PKCE S256, respuesta `401` + `WWW-Authenticate` con metadatos del
recurso protegido). **No** usan `client_credentials` máquina a máquina: cada usuario inicia sesión. Callback OAuth para
las apps de Claude: `https://claude.ai/api/mcp/auth_callback`. Ver
[autenticación de conectores de Claude](https://claude.com/docs/connectors/building/authentication).

Qué significa para este proyecto:
- **Demo / datos públicos de solo lectura:** authless es aceptable **solo** sin la herramienta de escritura y por un
  tiempo limitado.
- **Uso real:** la app está lista para ambas opciones, elegidas por configuración
  ([guía de despliegue en AWS](docs/guides/aws-deployment.es.md)):
  - **Directo** (funciona en el plan gratuito de AWS): el perfil `aws` valida JWT, `MCP_REQUIRED_SCOPE` limita `/mcp` a
    un scope, y `MCP_RESOURCE_URL` + `MCP_AUTHORIZATION_SERVERS` publican los metadatos RFC 9728 y la pista
    `WWW-Authenticate … resource_metadata` para que los clientes MCP descubran tu servidor de autorización (que debe
    soportar DCR o CIMD para los conectores de Claude.ai).
  - **Detrás de Amazon Bedrock AgentCore Gateway** (plan de pago, ADR-0009): el gateway autentica a los clientes y llama
    a `/mcp` con un token OAuth client credentials que incluye `MCP_REQUIRED_SCOPE`.

### 7.2 Otra aplicación usando lenguaje natural (sin código de IA en el cliente)
```bash
curl -X POST https://<tu-api>/api/v1/chat \
  -H "Authorization: Bearer <JWT>" -H "Content-Type: application/json" \
  -d '{"message":"¿Tienen botas impermeables en stock?"}'
# → {"conversationId":"…","answer":"…","guardrail":{"input":"NONE","output":"NONE","reasons":[]},"usage":{…}}
```
```java
// Java (Spring RestClient)
record Chat(String conversationId, String message) {}
var answer = RestClient.create("https://<tu-api>")
        .post().uri("/api/v1/chat")
        .header("Authorization", "Bearer " + jwt)
        .body(new Chat(null, "¿Qué chaquetas hay en stock?"))
        .retrieve().body(Map.class);
```
```javascript
// JavaScript / TypeScript
const res = await fetch("https://<tu-api>/api/v1/chat", {
  method: "POST",
  headers: { "Content-Type": "application/json", Authorization: `Bearer ${jwt}` },
  body: JSON.stringify({ message: "¿Qué chaquetas hay en stock?" })
});
const { answer, conversationId } = await res.json();   // reenvía conversationId para continuar
```
Usa **`/api/v1/chat`** cuando el cliente no tiene un LLM (tú pagas Bedrock y los guardrails se aplican en el
servidor). Usa **`/mcp`** cuando el cliente es un agente de IA con su propio modelo (él paga su modelo; tú solo sirves
las herramientas).

## 8. Desplegarlo

| Opción | Esfuerzo | Para qué | Notas |
|---|---|---|---|
| **A. Túnel temporal** — [guía](docs/guides/local-demo.es.md) | minutos | Demo para otra persona o cuenta de Claude | `cloudflared tunnel --url http://localhost:8080` da una URL HTTPS pública gratis (sin cuenta de Cloudflare); URL del conector = `https://<túnel>/mcp`. Tu PC debe seguir encendida. Sin autenticación ⇒ `CREATE_ORDER_ENABLED=false`, comparte la URL en privado y cierra el túnel al terminar |
| **B. Arquitectura objetivo en AWS** (recomendada) | días | QA/PROD, usuarios y agentes reales | ECS Fargate ARM64 + ALB interno + API Gateway (WAF, Cognito) para `/api/v1/*`; AgentCore Gateway (o una puerta OAuth) para `/mcp`; Valkey; Secrets Manager; endpoints de VPC. Ver [arquitectura](docs/architecture/architecture.md) y ADR-0002/0003/0009 |
| **C. AWS de bajo costo (plan gratuito)** — [guía](docs/guides/aws-deployment.es.md) | horas | Pruebas y demos en AWS | Perfil **`aws`**: una tarea ECS Fargate + Cognito + Bedrock, caché en memoria, herramientas de solo lectura; HTTPS con ALB+ACM o un túnel de Cloudflare |
| **D. AgentCore Gateway** (plan de pago) — [guía](docs/guides/aws-deployment.es.md#3-camino-b--agentcore-gateway-plan-de-pago) | horas | MCP para agentes de terceros con OAuth gestionado y políticas por herramienta | Target MCP server del gateway → `/mcp` con OAuth client credentials; la app define `MCP_REQUIRED_SCOPE` |

Lista de verificación antes de que otra persona se conecte:
- [ ] `create_order` eliminado o desactivado (release 1 de solo lectura).
- [ ] Solo HTTPS; `app.security.enabled=true` con un emisor real (`JWT_ISSUER_URI`).
- [ ] OAuth (DCR/CIMD) o AgentCore Gateway delante de `/mcp` para conectores de Claude/ChatGPT.
- [ ] Bedrock Guardrails en modo `BEDROCK` con versión numerada; límites de uso (usage plans de API Gateway / WAF).
- [ ] Logs sin prompts ni respuestas a nivel INFO en QA/PROD; alarmas de presupuesto para el uso de Bedrock.

La infraestructura como código (Terraform) y el CI/CD (GitHub Actions con OIDC) son el siguiente hito ([`infra/`](infra/)).

## 9. Por qué esta arquitectura

| Decisión | Elección | Por qué | ADR |
|---|---|---|---|
| Lenguaje/framework | Java 25 + Spring Boot 4 + Spring AI | Mismo stack que las APIs empresariales típicas; herramientas tipadas; Spring Security, Actuator y Micrometer incluidos | [0001](docs/adr/0001-build-tool-maven.md) |
| LLM | Claude Haiku 4.5 en Amazon Bedrock (Converse + herramientas) | Los datos se quedan en tu cuenta de AWS; IAM en lugar de API keys; rápido y barato para enrutar herramientas | — (decisión de producto; ver [arquitectura](docs/architecture/architecture.md)) |
| Seguridad | Bedrock Guardrails en entrada y salida + herramientas acotadas + JWT | Defensa en profundidad contra inyección de prompts, fuga de datos personales y exceso de autonomía | [0004](docs/adr/0004-guardrails-defense-in-depth.md) |
| MCP | Dentro del mismo servicio, Streamable HTTP sin estado | Un solo desplegable; reutiliza validación y seguridad de la API; escala horizontalmente sin sesiones pegajosas | [0008](docs/adr/0008-mcp-server-stateless-and-agentcore-option.md) |
| Puerta MCP | AgentCore Gateway para agentes externos (híbrido) | OAuth gestionado, políticas por herramienta y límites de uso para agentes de terceros | [0009](docs/adr/0009-agentcore-gateway-role.md) |
| Cómputo | ECS Fargate ARM64 | JVM caliente (sin arranques en frío), bucles de herramientas largos, rol IAM por tarea, ~20% más barato en Graviton | [0002](docs/adr/0002-compute-ecs-fargate.md) |
| Borde | API Gateway REST + WAF + VPC Link | Autenticación, límites y filtrado de ataques antes del servicio | [0003](docs/adr/0003-api-gateway-rest-vpc-link.md) |
| Identidad | IAM Identity Center (personas), roles de tarea (cargas), OIDC (CI) | Ninguna credencial de larga duración | [0005](docs/adr/0005-aws-identity-and-credentials.md) |
| Local | Floci para la infraestructura AWS + Bedrock real (u Ollama sin conexión) | Ciclo local barato; Floci no emula Guardrails | [0006](docs/adr/0006-local-floci-hybrid.md) |
| Caché/memoria | Valkey (ElastiCache Serverless) | Resultados de herramientas y memoria de conversación de 24 h compartidos por todas las tareas | [0007](docs/adr/0007-caching-strategy.md) |

### 9.1 Por qué Amazon Bedrock

El endpoint de chat necesita un LLM capaz de llamar herramientas. El proyecto usa **Claude Haiku 4.5 a través de
Amazon Bedrock**:

| Motivo | Qué aporta |
|---|---|
| **Los datos se quedan en tu cuenta y región de AWS** | Preguntas y respuestas se procesan dentro de AWS; importante para empresas que ya alojan allí sus datos |
| **IAM en lugar de API keys** | Roles de tarea en ECS, IAM Identity Center para desarrolladores, auditoría con CloudTrail — no hay una clave secreta que se pueda filtrar |
| **Guardrails gestionados** | Detección de inyección de prompts, enmascarado de datos personales, temas prohibidos y filtros de contenido en español e inglés, sobre entrada y salida (`ApplyGuardrail`) |
| **Red privada** | Endpoints de VPC: el tráfico al modelo no sale de la red de AWS |
| **Elección de modelos** | Claude y otros modelos detrás de la misma API Converse; se cambia por configuración |
| **Pago por uso** | Sin servidores para el modelo; el prompt caching baja costo y latencia |
| **Plataforma de agentes** | AgentCore Gateway puede publicar las herramientas MCP para agentes externos con OAuth y políticas |

Alternativas y compromisos: la **API de Anthropic** directa es más simple (una API key) y recibe antes las novedades de
Claude, pero no se integra con IAM, VPC ni Guardrails de AWS; **OpenAI u otros proveedores** funcionan con Spring AI
cambiando la configuración; **Ollama** (incluido como perfil sin conexión) es gratis y privado, pero más lento y menos
preciso. Recuerda que **la ruta MCP no usa Bedrock**: el cliente de IA que se conecta trae su propio modelo.

### 9.2 Por qué Floci, y cuándo usar una cuenta real de AWS

[Floci](https://hub.docker.com/r/floci/floci) es un **emulador local de AWS** que corre en Docker (`localhost:4566`). En
este proyecto ofrece **Secrets Manager** y **SSM Parameter Store** (sembrados por `scripts/floci-init.sh`) y un
**stub/proxy de Bedrock Runtime**, de modo que la aplicación arranca con el mismo código del AWS SDK que usa en QA/PROD
— solo cambia el endpoint (`app.aws.credentials-mode: FLOCI`).

| | **Floci (emulador local)** | **Cuenta real de AWS** |
|---|---|---|
| Costo | Gratis | Pago por uso (tokens de Bedrock, Guardrails, infraestructura) |
| Cuenta / credenciales | Ninguna (claves ficticias `test/test`) | Cuenta de AWS + login con IAM Identity Center |
| Internet | Funciona sin conexión | Necesario |
| Velocidad de desarrollo | Arranque y reinicio instantáneos, datos repetibles | Más lento; estado compartido |
| Riesgo | Sin facturas, ningún dato sale de tu PC | Una mala configuración puede costar dinero o exponer datos |
| Fidelidad | Aproximada: las APIs tienen la misma forma, pero no todos los comportamientos, límites o errores de AWS | Exactamente lo que harán QA/PROD |
| **Bedrock (Claude)** | **Stub** (respuesta fija, sin herramientas) o **proxy a Ollama** — no hay Claude real | Claude real con herramientas |
| **Bedrock Guardrails** | **No se emula** (la app usa su guardrail local) | Guardrails reales |
| Permisos IAM | No se aplican como en AWS | Se aplican — detecta permisos faltantes a tiempo |
| AgentCore Gateway | Solo el plano de control (el plano de datos es un stub) | Real |

**Usa Floci cuando** desarrollas la API REST, las herramientas MCP o la configuración; ejecutas pruebas automáticas y
CI; trabajas sin conexión; haces una demo de la ruta MCP para otra cuenta de Claude; o no tienes (o no quieres gastar)
presupuesto de AWS.

**Usa una cuenta real de AWS cuando** necesitas respuestas reales de Claude y calidad real en el uso de herramientas,
el comportamiento real de Guardrails, validar IAM/VPC/permisos, medir rendimiento o costos, o desplegar en QA/PROD.

El modelo híbrido recomendado (ADR-0006): **Floci para la infraestructura + Bedrock real solo para las llamadas de IA**
(perfil `local`), o Floci + Ollama si no tienes cuenta de AWS (perfil `local,local-offline`).

## 10. Cuándo usarlo (y cuándo no)

**Encaja bien**
- Ya tienes **APIs REST en Java/Spring** y quieres acceso en lenguaje natural y por MCP **sin un segundo servicio ni
  otro lenguaje**.
- Contextos **regulados o empresariales**: los datos deben quedarse en tu cuenta de AWS y necesitas IAM, auditoría,
  guardrails y red privada.
- Varios consumidores a la vez: tus frontends (endpoint de chat) **y** agentes de IA externos (MCP).
- Tráfico constante y bucles de herramientas largos, donde una JVM caliente supera a los arranques en frío.

**Probablemente no es lo mejor**
- Un prototipo rápido o hackathon: los SDK de MCP en Python o TypeScript son más rápidos para empezar.
- Tráfico muy bajo y a picos, donde escalar a cero importa más que la latencia: considera Lambda/serverless o
  AgentCore Runtime.
- Tu API no está en la JVM y no quieres Java: construye el MCP en el lenguaje de tu API.
- Solo necesitas exponer un OpenAPI existente como herramientas MCP, sin lógica propia: puede bastar con un gateway sin
  código (OpenAPI → MCP).

## 11. Comparación con otros lenguajes y formas de implementar MCP

### 11.1 Lenguaje / SDK
Niveles de los SDK oficiales de MCP (según [modelcontextprotocol.io/docs/sdk](https://modelcontextprotocol.io/docs/sdk)):
Nivel 1 TypeScript, Python, C#, Go, Rust, Ruby · Nivel 2 **Java** (usado aquí a través de Spring AI) · Nivel 3 Swift,
PHP, Kotlin.

| Opción | Ventajas | Desventajas |
|---|---|---|
| **Java + Spring AI (este proyecto)** | Mismo runtime y equipo que las APIs Spring; tipado fuerte; Spring Security/Actuator/Micrometer; las anotaciones `@Tool` convierten métodos en herramientas MCP; operación madura en AWS | Memoria y arranque de la JVM (mitigado con tareas Fargate calientes); las novedades del protocolo suelen llegar antes a los SDK de nivel 1; Spring AI evoluciona rápido (fija versiones) |
| TypeScript (SDK oficial) | Implementación de referencia, novedades primero, ecosistema enorme, ideal para edge/serverless | Un servicio aparte junto a una API Java; DTOs y validaciones duplicados |
| Python (SDK oficial / FastMCP) | Lo más rápido para prototipar; ideal para equipos de datos/ML | Servicio aparte; tipado y rendimiento menores para APIs de mucho tráfico |
| C# / .NET | Nivel 1; natural para equipos .NET | El mismo costo de "servicio aparte" si tu API es Java |
| Go / Rust | Binarios pequeños, poca memoria, arranque rápido | Menos facilidades de frameworks de IA; más código para esquemas de herramientas y guardrails |

### 11.2 Forma de implementarlo
| Forma | Ventajas | Desventajas |
|---|---|---|
| **MCP dentro del servicio de la API (este)** | Sin salto de red extra; reutiliza validación, seguridad y observabilidad; un solo desplegable | El MCP escala con la API; acoplamiento (mitigado: las herramientas son una capa fina sobre una interfaz de gateway) |
| Servidor MCP separado que llama a la API REST | Despliegue y escalado independientes; cualquier lenguaje | Salto y latencia extra; contratos duplicados |
| Gateway sin código (p. ej. destino OpenAPI de AgentCore Gateway) | Cero código: `openapi.yaml` → herramientas | Menos control sobre descripciones, guardrails y reglas de negocio |
| MCP serverless (Lambda / Workers) | Pago por uso, escala a cero | Arranques en frío y límites de tiempo para bucles largos |
| Runtime de agentes gestionado (AgentCore Runtime) | Aislamiento por sesión, precio por consumo | Más nuevo, más dependencia del proveedor, menos control de la JVM |
| Servidor local por stdio | Lo más simple para el escritorio de un desarrollador | No se puede compartir; sin autenticación multiusuario |

## 12. Configuración, perfiles e identidad en AWS

| Perfil | LLM | Guardrail | Secretos | Identidad AWS | Swagger UI |
|---|---|---|---|---|---|
| `local` | Bedrock real | LOCAL o BEDROCK | Floci | perfil de IAM Identity Center | sí |
| `local,local-offline` | Ollama | LOCAL | Floci | ninguna | sí |
| `local,floci-bedrock` | stub de Floci | LOCAL | Floci | ninguna | sí |
| **`aws`** (bajo costo) | Bedrock | BEDROCK (versión numerada) | variables de entorno | rol de tarea ECS | sí (`API_DOCS_ENABLED`) |
| `qa` | Bedrock (endpoint de VPC) | BEDROCK (versión numerada) | secretos de ECS → variables | rol de tarea ECS | sí (la API exige JWT) |
| `prod` | Bedrock (endpoint de VPC) | BEDROCK (versión numerada) | secretos de ECS → variables | rol de tarea ECS | no |

Conexión a AWS en QA/PROD — **sin claves**: el rol de tarea de ECS entrega credenciales temporales
(`credentials-mode: DEFAULT`) con mínimo privilegio (ARN del modelo/perfil de inferencia, ARN del guardrail, secreto de
la app). Secretos: Secrets Manager → `secrets` de la task definition → variables de entorno. CI/CD: GitHub Actions con
OIDC → rol de despliegue por entorno. Personas: IAM Identity Center. Ver
[ADR-0005](docs/adr/0005-aws-identity-and-credentials.md). Variables de entorno: [`.env.example`](.env.example).

## 13. Pruebas, estructura y seguridad

```bash
./mvnw verify          # Windows: mvnw.cmd verify — pruebas unitarias e integración (sin AWS ni Docker)
```
La prueba de integración arranca toda la app y comprueba la API REST, el `tools/list` de MCP y el OpenAPI generado.

```
src/main/java/io/github/adalberto/bedrockmcp/
├── chat/        POST /api/v1/chat — ChatService (Bedrock Converse + herramientas + memoria)
├── tools/       métodos @Tool = herramientas MCP (search_products, get_product, create_order)
├── catalog/     API REST de ejemplo (sustitúyela por la tuya)
├── backend/     cliente tipado que usan las herramientas para llamar a la API REST
├── guardrail/   implementaciones de guardrail Bedrock / local / sin efecto
├── config/      seguridad, OpenAPI, herramientas MCP, clientes AWS, caché, propiedades
└── web/         manejo de errores RFC 9457
docs/  api/ (OpenAPI, página Swagger, requests.http) · architecture/ · adr/ · runbooks/
```

Seguridad: repositorio público — nunca subas secretos, credenciales ni ids de cuenta de AWS. Reporta vulnerabilidades
como se indica en [SECURITY.md](SECURITY.md).

Licencia: [Apache-2.0](LICENSE).
