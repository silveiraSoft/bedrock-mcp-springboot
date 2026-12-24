# Demo local: ejecútalo en tu PC con Floci y compártelo con otra cuenta de Claude (Cloudflare Tunnel)

> 🇬🇧 [English version](local-demo.md) · Volver al [README](../../README.es.md)

Objetivo: ejecutar **bedrock-mcp-springboot** en tu computadora y que **otra persona** lo use desde **su propia cuenta
de Claude** (o cualquier cliente MCP) a través de una URL HTTPS pública temporal. No necesitas cuenta de AWS.

```mermaid
flowchart LR
  P["Claude de la otra persona<br/>(claude.ai / Desktop)"] -->|HTTPS /mcp| CF["Túnel rápido de Cloudflare<br/>https://aleatorio.trycloudflare.com"]
  CF -->|conexión saliente<br/>desde tu PC| APP["Tu PC: Spring Boot :8080<br/>/mcp · /api/v1/* · /swagger-ui.html"]
  APP --- D["Docker: Floci :4566 · Valkey :6379 · Ollama :11434"]
```

En la ruta MCP, el modelo de IA es el Claude de la otra persona: entiende la pregunta y llama a tus herramientas. Tu
PC solo ejecuta esas llamadas contra la API REST, así que **esta demo no necesita Bedrock**.

---

## 1. Requisitos (una vez)

| Herramienta | Instalación | Comprobar |
|---|---|---|
| JDK 25 | Instalador de Temurin/Corretto | `java -version` |
| Docker Desktop | docker.com | `docker compose version` |
| Git | git-scm.com (Windows: Git for Windows) | `git --version` |
| **cloudflared** | Windows: `winget install --id Cloudflare.cloudflared` (o el `.msi` de [GitHub releases](https://github.com/cloudflare/cloudflared/releases)) · macOS: `brew install cloudflared` · Linux: [pkg.cloudflare.com](https://pkg.cloudflare.com/) o el `.deb`/`.rpm` de GitHub releases | `cloudflared --version` |
| Node.js 18+ *(opcional)* | nodejs.org | `node -v` (para MCP Inspector) |

```bash
git clone https://github.com/silveiraSoft/bedrock-mcp-springboot.git
cd bedrock-mcp-springboot
```

## 2. Levantar la infraestructura local (Floci, Valkey, Ollama)

```bash
docker compose --profile offline up -d
docker exec ollama ollama pull qwen3:8b        # solo la primera vez, ~5 GB
docker compose ps                               # floci, valkey y ollama en ejecución; floci-init "exited (0)"
```

| Contenedor | Función |
|---|---|
| **floci** (`:4566`) | Emulador local de AWS: Secrets Manager y SSM Parameter Store para la app, y un stub/proxy de Bedrock |
| **floci-init** | Se ejecuta una vez: crea el secreto de la app y un parámetro de ejemplo en Floci y termina |
| **valkey** (`:6379`) | Caché de resultados de herramientas y memoria del chat (compatible con Redis) |
| **ollama** (`:11434`) | LLM local, lo usa solo `/api/v1/chat` en el perfil sin conexión |

## 3. Elegir de dónde saca la IA el endpoint de chat

El endpoint MCP no necesita nada de esto. Solo importa si también quieres mostrar `/api/v1/chat`.

| Modo | Perfiles | Requiere | Resultado |
|---|---|---|---|
| **A. Sin conexión (gratis)** — recomendado para la demo | `local,local-offline` | Solo Docker | Ollama responde y llama a las herramientas; guardrail local |
| B. Claude real en Bedrock | `local` | Cuenta de AWS + `aws sso login` ([guía](../runbooks/aws-sso-setup.md)) | Claude real + Guardrails reales opcionales; pago por uso |
| C. Stub de Bedrock en Floci | `local,floci-bedrock` | Solo Docker | Respuesta fija, sin herramientas — solo para probar el cableado |

## 4. Ejecutar la aplicación (solo lectura)

En cualquier demo pública, **desactiva `create_order`** para que nadie pueda crear pedidos a través de tu túnel.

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

Comprueba en local:
```bash
curl http://localhost:8080/actuator/health                       # {"status":"UP"}
curl "http://localhost:8080/api/v1/products?category=camping"
```
Swagger UI: <http://localhost:8080/swagger-ui.html>.

## 5. Abrir el túnel (túnel rápido de Cloudflare)

En una **segunda terminal** (deja la app corriendo):
```bash
cloudflared tunnel --url http://localhost:8080
```
cloudflared muestra una URL como `https://palabras-palabras-palabras.trycloudflare.com`. Esa es tu dirección pública
mientras el comando siga activo. Pruébala desde cualquier equipo:
```bash
curl https://<tu-subdominio>.trycloudflare.com/actuator/health

curl -s https://<tu-subdominio>.trycloudflare.com/mcp -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" -H "MCP-Protocol-Version: 2025-06-18" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
```
También puedes compartir `https://<tu-subdominio>.trycloudflare.com/swagger-ui.html` para que la otra persona vea la
documentación de la API.

## 6. La otra persona se conecta desde su cuenta de Claude

1. En Claude (web o escritorio): **Settings / Customize → Connectors → Add custom connector**.
2. Nombre: `bedrock-mcp-demo` · URL: `https://<tu-subdominio>.trycloudflare.com/mcp` · sin autenticación.
3. Activa el conector en un chat y pregunta, por ejemplo:
   - *"¿Qué productos de camping hay en stock y cuánto cuestan?"*
   - *"Which running shoes do you have and what do they cost?"*
4. Claude llama a `search_products` / `get_product` en tu PC y responde en lenguaje natural.

Los conectores personalizados dependen del plan de Claude de esa persona y, en organizaciones Team/Enterprise, de lo
que permita el owner. Otros clientes MCP (ChatGPT en modo desarrollador, Cursor, VS Code, MCP Inspector) y tus propias aplicaciones usan la misma
URL — ver la [guía de conexión al MCP](mcp-connection-guide.md) (en inglés) con la configuración de cada cliente y ejemplos de código.

## 7. ¿El túnel es gratis?

| Opción | Costo | Cuenta | Límites |
|---|---|---|---|
| **Túnel rápido** (`cloudflared tunnel --url …`, esta guía) | **Gratis** | **No hace falta** | URL aleatoria que **cambia en cada ejecución**; 200 peticiones simultáneas (luego HTTP 429); **sin Server-Sent Events (SSE)**; sin garantía de disponibilidad; pensado solo para pruebas y desarrollo |
| Túnel con nombre (dirección fija) | Incluido en el plan **gratuito** de Cloudflare Zero Trust (USD 0, hasta 50 usuarios) | Cuenta gratuita de Cloudflare | Para un nombre como `mcp.tudominio.com` normalmente necesitas **tu propio dominio** gestionado en Cloudflare — el dominio sí se paga (registrador) |

Notas:
- Todo lo demás en esta demo también es gratis: Floci, Valkey y Ollama corren en Docker en tu PC. Solo el modo B
  (Bedrock real) tiene costo, por petición.
- **Limitación de SSE:** el servidor MCP de este proyecto es **sin estado** y responde cada petición JSON-RPC con una
  respuesta HTTP normal, que es lo que soportan los túneles rápidos. Si algún cliente exige un flujo SSE y falla a
  través del túnel rápido, usa un túnel con nombre u otro proveedor de túneles.
- Tu PC debe seguir encendida y con las dos terminales abiertas; al detener `cloudflared`, la URL deja de funcionar.

Fuentes: [TryCloudflare (túneles rápidos)](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/do-more-with-tunnels/trycloudflare/) ·
[Planes de Cloudflare Zero Trust](https://www.cloudflare.com/plans/zero-trust-services/) ·
[Descargas de cloudflared](https://developers.cloudflare.com/cloudflare-one/networks/connectors/cloudflare-tunnel/downloads/).

## 8. Lista de seguridad

- [ ] `CREATE_ORDER_ENABLED=false` (solo lectura).
- [ ] Comparte la URL en privado (**no tiene autenticación**; cualquiera que la tenga puede llamar a las herramientas).
- [ ] Solo datos de ejemplo o públicos detrás del túnel — nunca una base de datos real de clientes.
- [ ] Cierra el túnel (`Ctrl+C`) al terminar; la próxima vez tendrás otra URL.
- [ ] Para algo más que una demo, usa las opciones de despliegue y OAuth del [README](../../README.es.md#7-que-otras-personas-cuentas-de-claude-y-aplicaciones-lo-usen).

## 9. Problemas comunes

| Síntoma | Solución |
|---|---|
| No encuentra `cloudflared` | Abre una terminal nueva después de instalarlo; en Windows revisa que la carpeta esté en el `PATH` |
| El túnel rápido no arranca | Quita o renombra `config.yaml` en tu carpeta `.cloudflared` (los túneles rápidos no funcionan si existe) |
| La URL del túnel da 502/1033 | La app no está corriendo en `:8080`; revisa la primera terminal |
| Claude dice que no puede conectarse | Usa la URL completa terminada en `/mcp`; prueba `tools/list` con curl a través del túnel |
| HTTP 429 | Se alcanzó el límite de peticiones del túnel rápido; espera o usa un túnel con nombre |
| `create_order` responde "disabled" | Es lo esperado en una demo de solo lectura |
| El chat va lento | Ollama en CPU es lento; la ruta MCP (Claude del otro lado) no se ve afectada |
